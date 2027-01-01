package cn.rally.notification;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.LongCodec;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
public class SeatNotificationService {
    public record Promotion(long athlete) {}
    private record Client(long athlete, SseEmitter stream) {}
    private final Set<Client> clients=ConcurrentHashMap.newKeySet();

    private final RTopic topic;

    SeatNotificationService(Optional<RedissonClient> redis) {
        topic=redis.map(r->r.getTopic("rally:promotions",LongCodec.INSTANCE)).orElse(null);
        if(topic!=null) topic.addListener(Long.class,(channel,user)->notifyLocal(user));
    }

    public SseEmitter connect(long athlete) throws IOException {
        var stream=new SseEmitter(300_000L);
        var client=new Client(athlete,stream);
        clients.add(client);
        stream.onCompletion(()->clients.remove(client));
        stream.onTimeout(()->clients.remove(client));
        stream.onError(e->clients.remove(client));
        stream.send(SseEmitter.event().comment("ready"));
        return stream;
    }

    // No booking or identity data on the wire. Clients re-read their own state.
    @TransactionalEventListener
    void promoted(Promotion event) {
        // The publishing node also subscribes, so successful sends have one delivery path.
        if(topic==null) notifyLocal(event.athlete());
        else topic.publishAsync(event.athlete()).whenComplete((count,error)->{
            if(error!=null || count==0) notifyLocal(event.athlete());
        });
    }

    private void notifyLocal(long user) {
        for(var c:clients) if(c.athlete()==user)
            send(c,SseEmitter.event().name("promoted").data("refresh"));
    }

    @Scheduled(fixedDelay=20000)
    void heartbeat() {
        for(var c:clients) send(c,SseEmitter.event().comment("keepalive"));
    }

    private void send(Client client,SseEmitter.SseEventBuilder event) {
        try {
            client.stream().send(event);
        } catch(IOException | IllegalStateException closed) {
            clients.remove(client);
        }
    }
}
