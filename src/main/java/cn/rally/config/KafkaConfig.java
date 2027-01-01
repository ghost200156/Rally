package cn.rally.config;

import cn.rally.component.cache.FeedCache;
import cn.rally.service.AsyncReservationService;
import cn.rally.service.ReservationTransactionService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;

@Configuration(proxyBeanMethods=false)
@Profile("cluster")
public class KafkaConfig {
    private final FeedCache feed;
    private final AsyncReservationService reservations;
    private final ReservationTransactionService bookings;

    public KafkaConfig(FeedCache feed,AsyncReservationService reservations,ReservationTransactionService bookings) {
        this.feed=feed;
        this.reservations=reservations;
        this.bookings=bookings;
    }

    @Bean
    KafkaAdmin.NewTopics rallyTopics() {
        return new KafkaAdmin.NewTopics(
                TopicBuilder.name("rally-reserve").partitions(4).replicas(1).build(),
                TopicBuilder.name("rally-note").partitions(4).replicas(1).build(),
                TopicBuilder.name("rally-expire").partitions(4).replicas(1).build());
    }

    @KafkaListener(topics="rally-reserve")
    public void reserve(String id) { reservations.consume(Long.parseLong(id)); }

    @KafkaListener(topics="rally-note")
    public void note(String id) { feed.invalidate(Long.parseLong(id)); }

    @KafkaListener(topics="rally-expire")
    public void expire(String id) { bookings.expire(Long.parseLong(id)); }
}
