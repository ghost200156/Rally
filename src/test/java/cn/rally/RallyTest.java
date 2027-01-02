package cn.rally;

import cn.rally.service.CommunityService;
import cn.rally.service.ReservationTransactionService;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class RallyTest {
    @Autowired ReservationTransactionService orders;
    @Autowired JdbcTemplate db;
    @Autowired CommunityService community;

    long count(String sql) { return db.queryForObject(sql,Long.class); }

    @Test void duplicateDeliveryAndExpiryReleaseOnlyOnce() {
        db.update("INSERT INTO lesson(id,starts,capacity,remaining) VALUES(901,?,1,1)",System.currentTimeMillis()+600000);
        String request=UUID.randomUUID().toString();
        assertEquals("BOOKED",orders.create(request,1,901));
        assertEquals("FULL",orders.create(UUID.randomUUID().toString(),2,901));
        long id=count("SELECT id FROM booking WHERE lesson_id=901");
        db.update("UPDATE booking SET deadline=0 WHERE id=?",id);
        orders.expire(id);
        orders.expire(id);
        orders.create(request,1,901);
        assertEquals(1,count("SELECT remaining FROM lesson WHERE id=901"));
        assertEquals(0,count("SELECT COUNT(*) FROM booking WHERE lesson_id=901 AND active=1"));
        assertThrows(ResponseStatusException.class,()->orders.change(1,id,true));
    }

    @Test void paidOrderSurvivesExpiryAndDuplicatePayment() {
        db.update("INSERT INTO lesson(id,starts,capacity,remaining) VALUES(902,?,1,1)",System.currentTimeMillis()+600000);
        orders.create(UUID.randomUUID().toString(),1,902);
        long id=count("SELECT id FROM booking WHERE lesson_id=902");
        assertThrows(ResponseStatusException.class,()->orders.change(2,id,true));
        orders.change(1,id,true);
        orders.change(1,id,true);
        orders.expire(id);
        assertEquals(1,count("SELECT COUNT(*) FROM booking WHERE lesson_id=902 AND state='PAID'"));
        assertEquals(0,count("SELECT remaining FROM lesson WHERE id=902"));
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
