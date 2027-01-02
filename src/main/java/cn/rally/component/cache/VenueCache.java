package cn.rally.component.cache;

import cn.rally.mapper.HomeMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import cn.rally.vo.VenueView;
import org.springframework.kafka.annotation.KafkaListener;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.redisson.api.RedissonClient;
import org.springframework.context.annotation.Profile;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
@Profile("cluster")
public class VenueCache {
    private final StringRedisTemplate redis;
    private final RedissonClient locks;
    private final ObjectMapper json;
    private final HomeMapper mapper;
    private final Cache<String,List<VenueView>> local=Caffeine.newBuilder()
            .maximumSize(1).expireAfterWrite(Duration.ofSeconds(5)).build();

    public VenueCache(StringRedisTemplate redis, RedissonClient locks, ObjectMapper json, HomeMapper mapper) {
        this.redis=redis;
        this.locks=locks;
        this.json=json;
        this.mapper=mapper;
    }

    public List<VenueView> venues(double lng,double lat) {
        String key="rally:catalog:v2";
        var data=local.get(key,this::loadCatalog);
        var results=redis.opsForGeo().radius(key+":geo",new Circle(new Point(lng,lat),new Distance(25,Metrics.KILOMETERS)),
                RedisGeoCommands.GeoRadiusCommandArgs.newGeoRadiusArgs().includeDistance().sortAscending());
        var distances=new java.util.HashMap<String,Double>();
        if(results!=null) for(var result:results)
            distances.put(result.getContent().getName(),result.getDistance().getValue());
        return data.stream().map(v->v.withDistance(distances.get(Long.toString(v.id())))).toList();
    }

    public record Catalog(long refreshAt,List<VenueView> items) {}
    private final java.util.concurrent.ExecutorService worker=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.atomic.AtomicBoolean refreshing=new java.util.concurrent.atomic.AtomicBoolean();

    @jakarta.annotation.PreDestroy
    void stop() { worker.shutdown(); }

    private Catalog read(String key) {
        String raw=redis.opsForValue().get(key);
        if(raw==null) return null;
        try { return json.readValue(raw,Catalog.class); }
        catch(java.io.IOException ex) { redis.delete(key); return null; }
    }

    private List<VenueView> loadCatalog(String key) {
        Catalog cached=read(key);
        if(cached==null) return rebuild(key);
        if(cached.refreshAt()<=System.currentTimeMillis() && refreshing.compareAndSet(false,true)) {
            worker.execute(()->{
                try { rebuild(key); local.invalidate(key); }
                finally { refreshing.set(false); }
            });
        }
        return cached.items();
    }

    private List<VenueView> rebuild(String key) {
        var lock=locks.getLock(key+":fill");
        lock.lock();
        try {
            Catalog current=read(key);
            if(current!=null && current.refreshAt()>System.currentTimeMillis()) return current.items();
            var data=mapper.venues();
            for(var v:data) redis.opsForGeo().add(key+":geo",new Point(v.lng(),v.lat()),Long.toString(v.id()));
            var catalog=new Catalog(System.currentTimeMillis()+120000,data);
            redis.opsForValue().set(key,json.writeValueAsString(catalog),Duration.ofSeconds(ThreadLocalRandom.current().nextInt(240,360)));
            return data;
        } catch(java.io.IOException ex) { throw new IllegalStateException(ex); }
        finally { lock.unlock(); }
    }

    public VenueView detail(long id) {
        String key="rally:venue:"+id;
        String raw=redis.opsForValue().get(key);
        try {
            if(raw!=null) return raw.isEmpty()?null:json.readValue(raw,VenueView.class);
            VenueView venue=mapper.venue(id);
            redis.opsForValue().set(key,venue==null?"":json.writeValueAsString(venue),
                    Duration.ofSeconds(venue==null?30:120));
            return venue;
        } catch(java.io.IOException ex) { throw new IllegalStateException(ex); }
    }

    @KafkaListener(topics="rally-venue")
    public void invalidate(String id) {
        String key="rally:catalog:v2";
        local.invalidate(key);
        redis.delete(List.of(key,"rally:venue:"+id));
    }
}
