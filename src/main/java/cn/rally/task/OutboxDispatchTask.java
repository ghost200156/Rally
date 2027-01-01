package cn.rally.task;

import java.nio.charset.StandardCharsets;
import org.apache.rocketmq.client.apis.*;
import org.apache.rocketmq.client.apis.producer.Producer;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("cluster")
public class OutboxDispatchTask {
    private final ClientServiceProvider client;
    private final Producer producer;
    private final JdbcTemplate db;

    OutboxDispatchTask(ClientServiceProvider client,Producer producer,JdbcTemplate db) {
        this.client=client;
        this.producer=producer;
        this.db=db;
    }

    // Delete only after broker acknowledgement. Both handlers tolerate re-delivery.
    @Scheduled(fixedDelay=1000)
    void send() {
        for(var row:db.queryForList("SELECT * FROM dispatch ORDER BY id LIMIT 100")) {
            String topic="rally-"+row.get("kind");
            long due=(long)row.get("due");
            try {
                var builder=client.newMessageBuilder().setTopic(topic).setKeys(row.get("id").toString())
                        .setBody(row.get("ref_id").toString().getBytes(StandardCharsets.UTF_8));
                if(due>0) builder.setDeliveryTimestamp(Math.max(due,System.currentTimeMillis()+1000));
                producer.send(builder.build());
                db.update("DELETE FROM dispatch WHERE id=?",row.get("id"));
            } catch(ClientException ex) {
                org.slf4j.LoggerFactory.getLogger(OutboxDispatchTask.class).warn("投递失败，保留事件 {}",row.get("id"),ex);
                break;
            }
        }
    }
}
