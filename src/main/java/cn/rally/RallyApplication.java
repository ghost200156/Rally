package cn.rally;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class RallyApplication {
    public static void main(String[] args) {
        SpringApplication.run(RallyApplication.class, args);
    }
}
