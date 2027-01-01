package cn.rally.task;

import cn.rally.service.ReservationTransactionService;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class InventoryRecoveryTask {
    private final ReservationTransactionService bookings;
    private final JdbcTemplate db;
    InventoryRecoveryTask(ReservationTransactionService bookings,JdbcTemplate db) { this.bookings=bookings; this.db=db; }

    @Scheduled(fixedDelayString="${rally.audit-ms:60000}",initialDelayString="${rally.audit-ms:60000}")
    public void audit() {
        // Discovery is non-locking. Re-read each mismatch in a separate transaction.
        db.queryForList("""
            SELECT l.id FROM lesson l LEFT JOIN booking b ON l.id=b.lesson_id AND b.active=1
            GROUP BY l.id,l.capacity,l.remaining,l.starts
            HAVING l.capacity-l.remaining<>SUM(CASE WHEN b.state IN ('HELD','CONFIRMED') THEN 1 ELSE 0 END)
                OR (l.starts>? AND l.remaining>0 AND SUM(CASE WHEN b.state='WAITING' THEN 1 ELSE 0 END)>0)
            """,Long.class,System.currentTimeMillis()).forEach(bookings::reconcile);
    }

    @Scheduled(fixedDelay=5000)
    void sweep() {
        long now=System.currentTimeMillis();
        db.queryForList("""
            SELECT DISTINCT lesson_id FROM booking JOIN lesson ON lesson.id=lesson_id
            WHERE (state='HELD' AND deadline<=?) OR (state='WAITING' AND starts<=?)
            """,Long.class,now,now).forEach(bookings::expire);
    }
}

@Component
@Profile("!cluster")
class LocalDispatch {
    private final JdbcTemplate db;
    LocalDispatch(JdbcTemplate db) { this.db=db; }

    @Scheduled(fixedDelay=10000)
    void clear() {
        // Local mode reads notes directly and uses the SQL expiry sweep.
        db.update("DELETE FROM dispatch WHERE due<=?",System.currentTimeMillis());
    }
}
