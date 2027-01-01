package cn.rally.component.cache;

import cn.rally.mapper.HomeMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import cn.rally.vo.VenueView;
import com.fasterxml.jackson.core.type.TypeReference;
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
        String key="rally:venues";
        var data=local.get(key,this::loadCatalog);
        var results=redis.opsForGeo().radius(key+":geo",new Circle(new Point(lng,lat),new Distance(25,Metrics.KILOMETERS)),
                RedisGeoCommands.GeoRadiusCommandArgs.newGeoRadiusArgs().includeDistance().sortAscending());
        var distances=new java.util.HashMap<String,Double>();
        if(results!=null) for(var result:results)
            distances.put(result.getContent().getName(),result.getDistance().getValue());
        return data.stream().map(v->v.withDistance(distances.get(Long.toString(v.id())))).toList();
    }

    private List<VenueView> loadCatalog(String key) {
        var lock=locks.getLock(key+":fill");
        try {
            String raw=redis.opsForValue().get(key);
            if(raw==null) {
                lock.lock();
                raw=redis.opsForValue().get(key);
                if(raw==null) {
                    var data=mapper.venues();
                    for(var v:data) redis.opsForGeo().add(key+":geo",new Point(v.lng(),v.lat()),Long.toString(v.id()));
                    raw=json.writeValueAsString(data);
                    redis.opsForValue().set(key,raw,Duration.ofSeconds(ThreadLocalRandom.current().nextInt(240,360)));
                }
            }
            return List.copyOf(json.readValue(raw,new TypeReference<List<VenueView>>(){}));
        } catch(java.io.IOException ex) {
            redis.delete(key);
            return mapper.venues();
        } finally {
            if(lock.isHeldByCurrentThread()) lock.unlock();
        }
    }
}
