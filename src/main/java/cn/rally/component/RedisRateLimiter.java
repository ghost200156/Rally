package cn.rally.component;

import cn.rally.annotation.RateLimit;
import java.util.List;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Aspect
@Component
@Profile("cluster")
public class RedisRateLimiter {
    private final StringRedisTemplate redis;
    private final jakarta.servlet.http.HttpServletRequest request;
    private final DefaultRedisScript<Long> limit=new DefaultRedisScript<>();

    RedisRateLimiter(StringRedisTemplate redis,jakarta.servlet.http.HttpServletRequest request) {
        this.request=request;
        this.redis=redis;
        limit.setLocation(new ClassPathResource("lua/rate_limit.lua"));
        limit.setResultType(Long.class);
    }

    @Before(value="@annotation(rule)",argNames="rule")
    public void limit(JoinPoint point,RateLimit rule) {
        if(rule.scope().isBlank() || rule.windowMs()<1 || rule.perUser()<1 || rule.perIp()<1 || rule.global()<1)
            throw new IllegalStateException("Invalid @RateLimit on "+point.getSignature());
        String prefix="rally:window:"+rule.scope()+":";
        Long n=redis.execute(limit,List.of(prefix+"user:"+userId(point),prefix+"ip:"+request.getRemoteAddr(),prefix+"global"),
                java.util.UUID.randomUUID().toString(),Integer.toString(rule.windowMs()),
                Integer.toString(rule.perUser()),Integer.toString(rule.perIp()),Integer.toString(rule.global()));
        if(n==null || n!=1) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"请稍后重试");
    }

    // Read the identity resolved by SessionAdvice, independent of argument order.
    private long userId(JoinPoint point) {
        var parameters=((MethodSignature)point.getSignature()).getMethod().getParameters();
        for(int i=0;i<parameters.length;i++) {
            var attr=parameters[i].getAnnotation(ModelAttribute.class);
            if(attr!=null && ("uid".equals(attr.value()) || "uid".equals(attr.name()))
                    && point.getArgs()[i] instanceof Long user) return user;
        }
        throw new IllegalStateException("@RateLimit requires a long uid model attribute");
    }
}
