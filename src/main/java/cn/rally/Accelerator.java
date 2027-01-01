package cn.rally;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.time.*;
import java.util.concurrent.ThreadLocalRandom;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.geo.*;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.*;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@Profile("cluster")
class Accelerator {
    private final StringRedisTemplate redis;
    private final RedissonClient locks;
    private final Community community;
    private final org.springframework.jdbc.core.JdbcTemplate db;
    private final ObjectMapper json;
    private final DefaultRedisScript<Long> limit=new DefaultRedisScript<>();

    @Bean(destroyMethod="shutdown")
    static RedissonClient locks(@Value("${spring.data.redis.host}") String host,
                                @Value("${spring.data.redis.port}") int port) {
        Config config=new Config();
        config.useSingleServer().setAddress("redis://"+host+":"+port);
        return Redisson.create(config);
    }

    Accelerator(StringRedisTemplate redis, RedissonClient locks, Community community,ObjectMapper json,
                org.springframework.jdbc.core.JdbcTemplate db) {
        limit.setLocation(new ClassPathResource("limit.lua")); limit.setResultType(Long.class);
        this.db=db; this.redis=redis; this.locks=locks; this.community=community; this.json=json;
    }

    void limit(long user) {
        Long n=redis.execute(limit,List.of("rally:limit:"+user));
        if(n==null || n>5) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"请稍后重试");
    }

    List<Map<String,Object>> venues(double lng,double lat) {
        String key="rally:venues";
        var lock=locks.getLock(key+":fill");
        try {
            String raw=redis.opsForValue().get(key);
            if(raw==null) {
                lock.lock();
                raw=redis.opsForValue().get(key);
                if(raw==null) {
                    var data=db.queryForList("SELECT * FROM venue");
                    for(var v:data) redis.opsForGeo().add(key+":geo",new Point((double)v.get("lng"),(double)v.get("lat")),v.get("id").toString());
                    raw=json.writeValueAsString(data);
                    redis.opsForValue().set(key,raw,Duration.ofSeconds(ThreadLocalRandom.current().nextInt(240,360)));
                }
            }
            List<Map<String,Object>> data=json.readValue(raw,new TypeReference<>(){});
            var results=redis.opsForGeo().radius(key+":geo",new Circle(new Point(lng,lat),new Distance(25,Metrics.KILOMETERS)),
                    RedisGeoCommands.GeoRadiusCommandArgs.newGeoRadiusArgs().includeDistance().sortAscending());
            if(results!=null) for(var r:results)
                for(var v:data) if(v.get("id").toString().equals(r.getContent().getName())) v.put("km",r.getDistance().getValue());
            return data;
        } catch(java.io.IOException ex) {
            redis.delete(key);
            return db.queryForList("SELECT * FROM venue");
        } finally {
            if(lock.isHeldByCurrentThread()) lock.unlock();
        }
    }

    void changed(long user,String kind) {
        if(kind.equals("follow")) redis.delete("rally:feed:"+user);
        if(kind.equals("punch")) {
            var today=LocalDate.now(Community.ZONE);
            String key="rally:punch:"+YearMonth.from(today);
            redis.opsForValue().setBit(key+":"+today.getDayOfMonth(),user,true);
            redis.expire(key+":"+today.getDayOfMonth(),Duration.ofDays(35));
        }
    }

    // Only cache IDs. Likes and follow state are always read from SQL.
    List<Map<String,Object>> firstPage(long user) {
        String key="rally:feed:"+user;
        var ids=redis.opsForZSet().reverseRange(key,0,9);
        if(ids==null || ids.isEmpty()) {
            var rows=community.feed(user,Long.MAX_VALUE,true);
            Set<ZSetOperations.TypedTuple<String>> page=new HashSet<>();
            for(var row:rows) page.add(ZSetOperations.TypedTuple.of(row.get("id").toString(),((Number)row.get("id")).doubleValue()));
            if(!page.isEmpty()) {
                redis.opsForZSet().add(key,page);
                redis.expire(key,Duration.ofSeconds(30));
            }
            return rows;
        }
        return community.pageByIds(user,ids);
    }

    void invalidate(long note) {
        long cursor=0;
        while(true) {
            var batch=db.queryForList("""
                SELECT f.athlete_id FROM following f JOIN note n ON n.athlete_id=f.author
                WHERE n.id=? AND f.athlete_id>? ORDER BY f.athlete_id LIMIT 500
                """,Long.class,note,cursor);
            if(batch.isEmpty()) return;
            redis.delete(batch.stream().map(i->"rally:feed:"+i).toList());
            cursor=batch.get(batch.size()-1);
        }
    }
}
