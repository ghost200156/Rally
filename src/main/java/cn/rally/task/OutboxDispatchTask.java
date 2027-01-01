package cn.rally.task;

import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("cluster")
public class OutboxDispatchTask {
    private final KafkaTemplate<String,String> producer;
    private final JdbcTemplate db;

    OutboxDispatchTask(KafkaTemplate<String,String> producer,JdbcTemplate db) {
        this.producer=producer;
        this.db=db;
    }

    // Delete only after broker acknowledgement. Both handlers tolerate re-delivery.
    @Scheduled(fixedDelay=1000)
    void send() {
        // Schedule in MySQL so a future expiry never blocks an immediate feed event.
        for(var row:db.queryForList("SELECT * FROM dispatch WHERE due<=? ORDER BY due,id LIMIT 100",
                System.currentTimeMillis())) {
            String topic="rally-"+row.get("kind");
            String ref=row.get("ref_id").toString();
            try {
                producer.send(topic,ref,ref).get();
                db.update("DELETE FROM dispatch WHERE id=?",row.get("id"));
            } catch(InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch(java.util.concurrent.ExecutionException | org.apache.kafka.common.KafkaException ex) {
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("Retry dispatch {}",row.get("id"),ex);
                break;
            }
        }
    }
}
