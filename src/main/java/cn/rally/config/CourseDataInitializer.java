package cn.rally.config;

import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class CourseDataInitializer implements ApplicationRunner {
    private final JdbcTemplate db;
    CourseDataInitializer(JdbcTemplate db) { this.db=db; }

    @Transactional
    public void run(ApplicationArguments args) {
        int[] hours={18,19,20,20,19,16,7,14};
        var tomorrow=LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(1);
        for(int i=0;i<hours.length;i++) {
            long start=tomorrow.plusDays(i/4).atTime(hours[i],i%2*30)
                    .atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli();
            db.update("UPDATE lesson SET starts=? WHERE id=? AND starts=0",start,i+1);
        }
        db.update("UPDATE note SET created=?-id*61000 WHERE created=0",System.currentTimeMillis());
    }
}
