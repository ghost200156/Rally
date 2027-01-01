package cn.rally.config;

import cn.rally.component.cache.FeedCache;
import cn.rally.service.AsyncReservationService;
import cn.rally.service.ReservationTransactionService;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.apache.rocketmq.client.apis.*;
import org.apache.rocketmq.client.apis.consumer.*;
import org.apache.rocketmq.client.apis.producer.Producer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("cluster")
public class RocketMqConfig {
    @Bean
    ClientServiceProvider provider() { return ClientServiceProvider.loadService(); }

    @Bean
    ClientConfiguration clientConfiguration(@Value("${rally.proxy}") String endpoint) {
        return ClientConfiguration.newBuilder().setEndpoints(endpoint)
                .setRequestTimeout(java.time.Duration.ofSeconds(15)).enableSsl(false).build();
    }

    @Bean(destroyMethod="close")
    Producer producer(ClientServiceProvider client,ClientConfiguration config) throws ClientException {
        return client.newProducerBuilder().setClientConfiguration(config).setTopics("rally-note","rally-expire","rally-reserve").build();
    }

    @Bean(destroyMethod="close")
    PushConsumer consumer(ClientServiceProvider client,ClientConfiguration config,FeedCache cache,
                          ReservationTransactionService bookings,AsyncReservationService async) throws ClientException {
        return client.newPushConsumerBuilder().setClientConfiguration(config).setConsumerGroup("rally-workers")
                .setSubscriptionExpressions(Map.of("rally-reserve",FilterExpression.SUB_ALL,"rally-note",FilterExpression.SUB_ALL,"rally-expire",FilterExpression.SUB_ALL))
                .setMessageListener(msg->{
                    long id=Long.parseLong(StandardCharsets.UTF_8.decode(msg.getBody()).toString());
                    if(msg.getTopic().equals("rally-note")) cache.invalidate(id);
                    else if(msg.getTopic().equals("rally-reserve")) async.consume(id);
                    else bookings.expire(id);
                    org.slf4j.LoggerFactory.getLogger(RocketMqConfig.class).info("Consumed {} ref={}",msg.getTopic(),id);
                    return ConsumeResult.SUCCESS;
                }).build();
    }
}
