package cn.rally.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("cluster")
public class RedissonConfig {
    @Bean(destroyMethod="shutdown")
    static RedissonClient locks(@Value("${spring.data.redis.host}") String host,
                                @Value("${spring.data.redis.port}") int port) {
        Config config=new Config();
        config.useSingleServer().setAddress("redis://"+host+":"+port);
        return Redisson.create(config);
    }
}
