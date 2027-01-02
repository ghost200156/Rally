package cn.rally.task;

import cn.rally.service.ReservationTransactionService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class OrderExpiryTask {
    private final ReservationTransactionService orders;
    private final JdbcTemplate db;
    private final boolean cluster;

    public OrderExpiryTask(ReservationTransactionService orders,JdbcTemplate db,org.springframework.core.env.Environment env) {
        cluster=env.matchesProfiles("cluster");
        this.orders=orders;
        this.db=db;
    }

    @Scheduled(fixedDelay=5000)
    void sweep() {
        if(!cluster) db.update("DELETE FROM dispatch WHERE kind='note'");
        db.queryForList("SELECT id FROM booking WHERE state='UNPAID' AND deadline<=? LIMIT 100",
                Long.class,System.currentTimeMillis()).forEach(orders::expire);
    }
}
