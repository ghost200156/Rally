package cn.rally;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import cn.rally.component.batch.ReservationBatchCoordinator;
import cn.rally.service.CommunityService;
import cn.rally.service.ReservationTransactionService;
import cn.rally.task.InventoryRecoveryTask;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class RallyTest {
    @Autowired ReservationTransactionService bookings;
    @Autowired ReservationBatchCoordinator reservations;
    @Autowired JdbcTemplate db;
    @Autowired CommunityService community;
    @Autowired InventoryRecoveryTask recovery;

    @Test void auditRepairsDriftWithoutOversellingOrSkippingTheQueue() {
        for(int i=201;i<=203;i++) db.update("INSERT INTO athlete(id,nickname) VALUES(?,?)",i,"audit"+i);
        db.update("INSERT INTO lesson(id,venue_id,starts,minutes,capacity,remaining) VALUES(950,1,?,60,1,1)",
                System.currentTimeMillis()+3600000);
        reservations.reserve(201,950);
        db.update("UPDATE lesson SET remaining=1 WHERE id=950");
        reservations.reserve(202,950);
        assertEquals(1,count("SELECT count(*) FROM booking WHERE lesson_id=950 AND state='HELD'"));
        recovery.audit();
        assertEquals(0,count("SELECT remaining FROM lesson WHERE id=950"));
        reservations.reserve(203,950);
        db.update("UPDATE lesson SET capacity=2 WHERE id=950");
        recovery.audit();
        recovery.audit();
        assertEquals(0,count("SELECT remaining FROM lesson WHERE id=950"));
        assertEquals(1,count("SELECT count(*) FROM booking WHERE athlete_id=202 AND state='HELD'"));
        assertEquals(1,count("SELECT count(*) FROM booking WHERE athlete_id=203 AND state='WAITING'"));
        db.update("UPDATE lesson SET capacity=4 WHERE id=950");
        recovery.audit();
        assertEquals(1,count("SELECT remaining FROM lesson WHERE id=950"));
    }

    long count(String sql) { return db.queryForObject(sql,Long.class); }

    @Test void reservationRechecksSoldOutSlotAfterExpiringAHold() {
        for(int i=311;i<=313;i++) db.update("INSERT INTO athlete(id,nickname) VALUES(?,?)",i,"full"+i);
        db.update("INSERT INTO lesson(id,venue_id,starts,minutes,capacity,remaining) VALUES(971,1,?,60,1,1)",
                System.currentTimeMillis()+3600000);
        reservations.reserve(311,971);
        db.update("UPDATE booking SET deadline=1 WHERE lesson_id=971");
        reservations.reserve(312,971);
        reservations.reserve(313,971);
        assertEquals(312,count("SELECT athlete_id FROM booking WHERE lesson_id=971 AND state='HELD'"));
        assertEquals(313,count("SELECT athlete_id FROM booking WHERE lesson_id=971 AND state='WAITING'"));
        assertEquals(0,count("SELECT remaining FROM lesson WHERE id=971"));
    }

    @Test void failedReservationsDoNotBlockTheNextBatch() {
        db.update("INSERT INTO athlete(id,nickname) VALUES(310,'retry')");
        db.update("INSERT INTO lesson(id,venue_id,starts,minutes,capacity,remaining) VALUES(970,1,1,60,1,1)");
        var error=assertThrows(org.springframework.web.server.ResponseStatusException.class,
                ()->reservations.reserve(310,970));
        assertEquals(409,error.getStatusCode().value());
        db.update("UPDATE lesson SET starts=? WHERE id=970",System.currentTimeMillis()+3600000);
        reservations.reserve(310,970);
        assertEquals(0,count("SELECT remaining FROM lesson WHERE id=970"));
    }

    @Test void mixedBatchIsIdempotentAndUsesOneExpiryEvent() {
        for(int i=301;i<=305;i++) db.update("INSERT INTO athlete(id,nickname) VALUES(?,?)",i,"batch"+i);
        long start=System.currentTimeMillis()+3600000;
        for(int id=960;id<=961;id++)
            db.update("INSERT INTO lesson(id,venue_id,starts,minutes,capacity,remaining) VALUES(?,1,?,60,2,2)",id,start);
        reservations.reserve(301,960);
        assertEquals(Set.of(301L),bookings.reserveBatch(961,List.of(301L,303L,303L,302L,305L,304L)));
        reservations.reserve(303,961);
        assertEquals(4,count("SELECT count(*) FROM booking WHERE lesson_id=961"));
        assertEquals(1,count("SELECT count(*) FROM dispatch WHERE ref_id=961"));
        assertEquals(0,count("SELECT remaining FROM lesson WHERE id=961"));
        assertEquals(List.of(303L,302L,305L,304L),db.queryForList(
                "SELECT athlete_id FROM booking WHERE lesson_id=961 ORDER BY id",Long.class));
        db.update("UPDATE booking SET deadline=1 WHERE lesson_id=961 AND state='HELD'");
        bookings.expire(961);
        assertEquals(List.of(305L,304L),db.queryForList(
                "SELECT athlete_id FROM booking WHERE lesson_id=961 AND state='HELD' ORDER BY id",Long.class));
    }

    @Test void simultaneousOverlappingLessonsTakeOnlyOneSeat() throws Exception {
        db.update("INSERT INTO athlete(id,nickname) VALUES(89,'runner')");
        long start=System.currentTimeMillis()+3600000;
        for(int i=0;i<3;i++)
            db.update("INSERT INTO lesson(id,venue_id,starts,minutes,capacity,remaining) VALUES(?,1,?,60,1,1)",
                    901+i,start+(i==2?3600000:0));
        var pool=Executors.newFixedThreadPool(2);
        var gate=new CyclicBarrier(2);
        try {
            var jobs=new ArrayList<Callable<Integer>>();
            for(long lesson:List.of(901L,902L)) jobs.add(()->{
                gate.await(5,TimeUnit.SECONDS);
                try {
                    reservations.reserve(89,lesson);
                    return 1;
                } catch(org.springframework.web.server.ResponseStatusException e) {
                    assertEquals(409,e.getStatusCode().value());
                    return 0;
                }
            });
            var results=pool.invokeAll(jobs);
            assertEquals(1,results.get(0).get()+results.get(1).get());
        } finally { pool.shutdownNow(); }
        assertEquals(1,count("SELECT sum(remaining) FROM lesson WHERE id IN(901,902)"));
        reservations.reserve(89,903);
        assertEquals(2,count("SELECT count(*) FROM booking WHERE athlete_id=89 AND active=1"));
    }

    @Test void raceForLastSeatAndPromoteOnce() throws Exception {
        for(int i=100;i<120;i++) db.update("INSERT INTO athlete(id,nickname) VALUES(?,?)",i,"test"+i);
        var pool=Executors.newFixedThreadPool(10);
        try {
            List<Callable<Void>> jobs=new ArrayList<>();
            for(int i=0;i<40;i++) {
                int user=100+i%20;
                jobs.add(()->{ reservations.reserve(user,3); return null; });
            }
            for(var task:pool.invokeAll(jobs)) task.get();
        } finally { pool.shutdownNow(); }
        String base=" FROM booking WHERE lesson_id=3 AND ";
        assertEquals(1,count("SELECT count(*)"+base+"state='HELD'"));
        assertEquals(19,count("SELECT count(*)"+base+"state='WAITING'"));
        long first=count("SELECT min(id)"+base+"state='WAITING'");
        db.update("UPDATE booking SET deadline=1 WHERE lesson_id=3 AND state='HELD'");
        bookings.expire(3);
        bookings.expire(3);
        assertEquals(first,count("SELECT id"+base+"state='HELD'"));
        assertEquals(0,count("SELECT remaining FROM lesson WHERE id=3"));
        assertEquals(18,count("SELECT count(*)"+base+"state='WAITING'"));
    }

    @Test void ownershipConfirmationAndCancellation() {
        db.update("INSERT INTO athlete(id,nickname) VALUES(88,'solo')");
        reservations.reserve(88,1);
        long id=count("SELECT id FROM booking WHERE athlete_id=88 AND lesson_id=1 AND state='HELD'");
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->bookings.change(5,id,true));
        bookings.change(88,id,true);
        bookings.change(88,id,true);
        bookings.expire(1);
        assertEquals(1,count("SELECT remaining FROM lesson WHERE id=1"));
        bookings.change(88,id,false);
        bookings.change(88,id,false);
        assertEquals(2,count("SELECT remaining FROM lesson WHERE id=1"));
        reservations.reserve(88,1);
        assertEquals(1,count("SELECT remaining FROM lesson WHERE id=1"));
    }

    @Test void socialActionsAreIdempotent() {
        community.publish(1,"一起跑步",2);
        for(int i=0;i<2;i++) {
            community.mark(2,"follow",1,true);
            community.mark(2,"punch",0,true);
            community.mark(2,"like",1,true);
        }
        assertEquals(1,count("SELECT count(*) FROM punch"));
        assertEquals(1,count("SELECT count(*) FROM applause"));
        assertEquals(2,community.feed(2,Long.MAX_VALUE,true).size());
        assertEquals(1,community.pageByIds(2,Set.of("1")).size());
        community.mark(2,"follow",1,false);
        assertTrue(community.feed(2,Long.MAX_VALUE,true).isEmpty());
    }
}
