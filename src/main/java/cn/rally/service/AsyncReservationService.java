package cn.rally.service;

import cn.rally.mapper.CourseMapper;
import cn.rally.repository.ReservationRepository;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@Profile("cluster")
public class AsyncReservationService {
    static final String DUE="rally:reserve:due";
    private final StringRedisTemplate redis;
    private final JdbcTemplate db;
    private final CourseMapper lessons;
    private final ReservationRepository repository;
    private final ReservationTransactionService bookings;
    private final TransactionTemplate tx;
    private final java.util.concurrent.ConcurrentMap<Long,Object> refills=new java.util.concurrent.ConcurrentHashMap<>();

    private static <T> DefaultRedisScript<T> script(String name,Class<T> type) {
        var script=new DefaultRedisScript<T>();
        script.setLocation(new ClassPathResource("lua/"+name+".lua"));
        script.setResultType(type);
        return script;
    }

    private static final DefaultRedisScript<String> ADMIT=script("reserve",String.class);
    private static final DefaultRedisScript<Long> RELEASE=script("calendar_release",Long.class);
    private static final DefaultRedisScript<Long> INIT=script("reserve_init",Long.class);
    private static final DefaultRedisScript<Long> ACK=script("reserve_ack",Long.class);
    private static final DefaultRedisScript<List> DUE_SCRIPT=script("reserve_due",List.class);

    AsyncReservationService(StringRedisTemplate redis,JdbcTemplate db,CourseMapper lessons,
                            ReservationRepository repository,ReservationTransactionService bookings,
                            PlatformTransactionManager manager) {
        this.redis=redis;
        this.db=db;
        this.lessons=lessons;
        this.repository=repository;
        this.bookings=bookings;
        tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionTemplate.ISOLATION_READ_COMMITTED);
    }

    private List<String> keys(long lesson) {
        String base="rally:reserve:"+lesson;
        return List.of(base+":snapshot",base+":pending",base+":queue",DUE);
    }

    // Invalidate before commit under the lesson lock. A refill waits for commit or rollback.
    @org.springframework.context.event.EventListener
    public void invalidate(ReservationTransactionService.InventoryChanged change) {
        redis.delete(keys(change.lesson()).get(0));
    }

    @org.springframework.context.event.EventListener
    public void release(ReservationTransactionService.CalendarReleased event) {
        redis.execute(RELEASE,List.of(),""+event.user(),""+event.lesson(),"");
    }

    public record Ticket(String status,String requestId) {}

    public Ticket submit(long user,long lesson) {
        String request=UUID.randomUUID().toString();
        var keys=keys(lesson);
        for(int attempt=0;attempt<4;attempt++) {
            String answer=redis.execute(ADMIT,keys,""+lesson,""+user,request,""+System.currentTimeMillis());
            switch(answer) {
                case "COLD" -> {
                    // Coalesce concurrent cold starts per lesson on this node.
                    Object loaded=refills.computeIfAbsent(lesson,id->{
                        if(!Boolean.TRUE.equals(redis.hasKey(keys.get(0))))
                            tx.executeWithoutResult(s->initialize(id,keys));
                        return new Object();
                    });
                    refills.remove(lesson,loaded);
                }
                case "OVERLAP","CLOSED" -> throw new ResponseStatusException(CONFLICT);
                case "ACTIVE" -> { return new Ticket("ACTIVE",null); }
                default -> {
                    String[] parts=answer.split(":");
                    return new Ticket(parts[0],parts[1]);
                }
            }
        }
        throw new ResponseStatusException(SERVICE_UNAVAILABLE);
    }

    private void initialize(long lesson,List<String> keys) {
        var slot=lessons.lockForReservation(lesson);
        if(slot==null) throw new ResponseStatusException(NOT_FOUND);
        if(Boolean.TRUE.equals(redis.hasKey(keys.get(0)))) return;
        var args=new ArrayList<>(List.of(""+slot.starts(),""+repository.available(lesson),""+slot.minutes()));
        args.addAll(db.queryForList("SELECT athlete_id FROM booking WHERE lesson_id=? AND active=1",String.class,lesson));
        redis.execute(INIT,keys,args.toArray());
    }

    public String result(long user,UUID id) {
        return db.queryForList("SELECT outcome FROM reservation_result WHERE athlete_id=? AND request_id=?",
                String.class,user,id.toString()).stream().findFirst().orElse("PENDING");
    }

    public List<String> due() {
        long now=System.currentTimeMillis();
        List<?> rows=redis.execute(DUE_SCRIPT,List.of(DUE),""+now,""+(now+5000));
        return rows.stream().map(Object::toString).toList();
    }

    // A message wakes one course. Its Redis FIFO, not broker delivery order, determines priority.
    public void consume(long lesson) {
        var keys=keys(lesson);
        var batch=tx.execute(s->{
            Long start=lessons.lock(lesson);
            var rows=redis.opsForList().range(keys.get(2),0,63);
            if(rows.isEmpty()) return rows;
            var requests=new LinkedHashMap<String,Long>();
            var reserved=new HashSet<Long>();
            for(String row:rows) {
                String[] parts=row.split(":");
                long user=Long.parseLong(parts[0]);
                requests.put(parts[2],user);
                if(parts[1].equals("RESERVED")) reserved.add(user);
            }
            // A crash between MySQL commit and Redis acknowledgement replays a committed prefix.
            String params=String.join(",",Collections.nCopies(requests.size(),"?"));
            db.queryForList("SELECT request_id FROM reservation_result WHERE request_id IN ("+params+")",
                    String.class,requests.keySet().toArray()).forEach(requests::remove);
            if(requests.isEmpty()) return rows;
            boolean closed=start==null || start<=System.currentTimeMillis();
            Set<Long> conflicts=closed ? Set.of() : bookings.reserveBatch(lesson,List.copyOf(requests.values()),reserved);
            db.batchUpdate("INSERT INTO reservation_result(request_id,athlete_id,lesson_id,outcome) VALUES (?,?,?,?)",
                    requests.entrySet().stream().map(entry->new Object[]{entry.getKey(),entry.getValue(),lesson,
                            closed?"CLOSED":conflicts.contains(entry.getValue())?"CONFLICT":"BOOKED"}).toList());
            return rows;
        });
        if(!batch.isEmpty()) {
            // Include committed replays. Do not acknowledge if cleanup fails.
            var ids=batch.stream().map(row->row.substring(row.lastIndexOf(':')+1)).toList();
            String params=String.join(",",Collections.nCopies(ids.size(),"?"));
            db.query("SELECT athlete_id,request_id FROM reservation_result WHERE outcome IN ('CONFLICT','CLOSED') "
                    +"AND request_id IN ("+params+")",rs->{
                redis.execute(RELEASE,List.of(),rs.getString(1),""+lesson,rs.getString(2));
            },ids.toArray());
            var args=new ArrayList<>(List.of(""+lesson,""+System.currentTimeMillis()));
            args.addAll(batch);
            redis.execute(ACK,keys,args.toArray());
        }
    }
}
