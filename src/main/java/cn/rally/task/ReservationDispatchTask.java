package cn.rally.task;

import cn.rally.service.AsyncReservationService;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("cluster")
public class ReservationDispatchTask {
    private final KafkaTemplate<String,String> producer;
    private final AsyncReservationService reservations;

    ReservationDispatchTask(KafkaTemplate<String,String> producer,AsyncReservationService reservations) {
        this.producer=producer;
        this.reservations=reservations;
    }

    @Scheduled(fixedDelay=50)
    void send() {
        for(String lesson:reservations.due()) {
            producer.send("rally-reserve",lesson,lesson).whenComplete((receipt,error)->{
                if(error!=null) org.slf4j.LoggerFactory.getLogger(getClass()).warn("Retry lesson {}",lesson,error);
            });
        }
    }
}
