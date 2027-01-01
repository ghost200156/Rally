package cn.rally.task;

import cn.rally.service.AsyncReservationService;
import java.nio.charset.StandardCharsets;
import org.apache.rocketmq.client.apis.ClientServiceProvider;
import org.apache.rocketmq.client.apis.producer.Producer;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("cluster")
public class ReservationDispatchTask {
    private final ClientServiceProvider client;
    private final Producer producer;
    private final AsyncReservationService reservations;

    ReservationDispatchTask(ClientServiceProvider client,Producer producer,AsyncReservationService reservations) {
        this.client=client;
        this.producer=producer;
        this.reservations=reservations;
    }

    @Scheduled(fixedDelay=50)
    void send() {
        for(String lesson:reservations.due()) {
            var message=client.newMessageBuilder().setTopic("rally-reserve").setKeys(lesson)
                    .setBody(lesson.getBytes(StandardCharsets.UTF_8)).build();
            producer.sendAsync(message).whenComplete((receipt,error)->{
                if(error!=null) org.slf4j.LoggerFactory.getLogger(getClass()).warn("Retry lesson {}",lesson,error);
            });
        }
    }
}
