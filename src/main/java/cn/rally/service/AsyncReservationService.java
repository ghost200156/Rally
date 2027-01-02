package cn.rally.service;

import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@Profile("cluster")
public class AsyncReservationService {
    public record Ticket(String status,String requestId) {}
    private static final String OUTBOX="rally:orders:unsent";
    private final StringRedisTemplate redis;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final KafkaTemplate<String,String> kafka;
    private final ReservationTransactionService orders;
    private final DefaultRedisScript<String> reserve=new DefaultRedisScript<>();
    private final DefaultRedisScript<Long> finish=new DefaultRedisScript<>();

    public AsyncReservationService(StringRedisTemplate redis,JdbcTemplate db,PlatformTransactionManager manager,
            KafkaTemplate<String,String> kafka,ReservationTransactionService orders) {
        this.redis=redis;
        this.db=db;
        this.tx=new TransactionTemplate(manager);
        this.kafka=kafka;
        this.orders=orders;
        reserve.setLocation(new ClassPathResource("lua/reserve.lua"));
        reserve.setResultType(String.class);
        finish.setLocation(new ClassPathResource("lua/order_finish.lua"));
        finish.setResultType(Long.class);
    }

    private List<String> keys(long lesson) {
        String base="rally:orders:"+lesson;
        return List.of(base+":stock",base+":pending",OUTBOX);
    }

    public void invalidate(long lesson) { redis.delete(keys(lesson).get(0)); }

    public Ticket submit(long user,long lesson) {
        String id=UUID.randomUUID().toString();
        String message=id+":"+user+":"+lesson;
        var keys=keys(lesson);
        for(int attempt=0;attempt<4;attempt++) {
            String answer=redis.execute(reserve,keys,""+user,id,""+System.currentTimeMillis(),message);
            switch(answer) {
                case "COLD" -> tx.executeWithoutResult(s->initialize(lesson,keys));
                case "FULL","CLOSED" -> throw new ResponseStatusException(CONFLICT,answer);
                case "ACTIVE" -> { return new Ticket("ACTIVE",null); }
                case "NEW" -> {
                    send(message);
                    return new Ticket("RESERVED",id);
                }
                default -> { return new Ticket("RESERVED",answer); }
            }
        }
        throw new ResponseStatusException(SERVICE_UNAVAILABLE);
    }

    private void initialize(long lesson,List<String> keys) {
        var slots=db.queryForList("SELECT starts,remaining FROM lesson WHERE id=? FOR UPDATE",lesson);
        if(slots.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
        if(Boolean.TRUE.equals(redis.hasKey(keys.get(0)))) return;
        var row=slots.get(0);
        var args=new ArrayList<>(List.of(row.get("starts").toString(),row.get("remaining").toString()));
        args.addAll(db.queryForList("SELECT athlete_id FROM booking WHERE lesson_id=? AND active=1",String.class,lesson));
        redis.execute(new DefaultRedisScript<>("""
                if redis.call('EXISTS',KEYS[1])==1 then return 0 end
                local stock=math.max(0,tonumber(ARGV[2])-redis.call('HLEN',KEYS[2]))
                redis.call('HSET',KEYS[1],'start',ARGV[1],'stock',stock)
                for i=3,#ARGV do redis.call('HSET',KEYS[1],ARGV[i],'1') end
                redis.call('EXPIRE',KEYS[1],60)
                return 1
                """,Long.class),keys,args.toArray());
    }

    private void send(String message) {
        try {
            kafka.send("rally-order",message.substring(message.lastIndexOf(':')+1),message)
                    .whenComplete((r,e)->{if(e!=null) warn(e);});
        } catch(RuntimeException e) { warn(e); }
    }

    private void warn(Throwable e) {
        org.slf4j.LoggerFactory.getLogger(getClass()).warn("Order retained for retry",e);
    }

    // Keep a recovery copy until the consumer commits, including across producer crashes.
    @Scheduled(fixedDelay=15000)
    void retry() {
        try(var cursor=redis.opsForHash().scan(OUTBOX,org.springframework.data.redis.core.ScanOptions.NONE)) {
            while(cursor.hasNext()) send(cursor.next().getValue().toString());
        }
    }

    public void consume(String message) {
        String[] fields=message.split(":");
        long lesson=Long.parseLong(fields[2]);
        orders.create(fields[0],Long.parseLong(fields[1]),lesson);
        redis.execute(finish,keys(lesson),fields[1],fields[0]);
    }
}
