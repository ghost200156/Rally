package cn.rally;

import java.nio.charset.StandardCharsets;
import jakarta.annotation.PreDestroy;
import org.apache.rocketmq.client.apis.*;
import org.apache.rocketmq.client.apis.consumer.*;
import org.apache.rocketmq.client.apis.producer.Producer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.Map;

@Component
@Profile("cluster")
class Events {
    private final ClientServiceProvider client=ClientServiceProvider.loadService();
    private final Producer producer;
    private final PushConsumer consumer;
    private final JdbcTemplate db;

    Events(@Value("${rally.proxy}") String endpoint,JdbcTemplate db,Accelerator cache,Bookings bookings) throws ClientException {
        this.db=db;
        var config=ClientConfiguration.newBuilder().setEndpoints(endpoint).setRequestTimeout(java.time.Duration.ofSeconds(15)).enableSsl(false).build();
        producer=client.newProducerBuilder().setClientConfiguration(config).setTopics("rally-note","rally-expire").build();
        consumer=client.newPushConsumerBuilder().setClientConfiguration(config).setConsumerGroup("rally-workers")
                .setSubscriptionExpressions(Map.of("rally-note",FilterExpression.SUB_ALL,"rally-expire",FilterExpression.SUB_ALL))
                .setMessageListener(msg->{
                    long id=Long.parseLong(StandardCharsets.UTF_8.decode(msg.getBody()).toString());
                    if(msg.getTopic().equals("rally-note")) cache.invalidate(id);
                    else bookings.expire(id);
                    org.slf4j.LoggerFactory.getLogger(Events.class).info("Consumed {} ref={}",msg.getTopic(),id);
                    return ConsumeResult.SUCCESS;
                }).build();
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
                org.slf4j.LoggerFactory.getLogger(Events.class).warn("投递失败，保留事件 {}",row.get("id"),ex);
                break;
            }
        }
    }

    @PreDestroy
    void close() throws java.io.IOException {
        consumer.close();
        producer.close();
    }
}
