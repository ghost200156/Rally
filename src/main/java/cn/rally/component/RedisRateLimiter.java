package cn.rally.component;

import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@Profile("cluster")
public class RedisRateLimiter {
    private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> limit=new DefaultRedisScript<>();

    RedisRateLimiter(StringRedisTemplate redis) {
        this.redis=redis;
        limit.setLocation(new ClassPathResource("lua/rate_limit.lua"));
        limit.setResultType(Long.class);
    }

    public void limit(long user) {
        Long n=redis.execute(limit,List.of("rally:limit:"+user));
        if(n==null || n>5) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"请稍后重试");
    }
}
