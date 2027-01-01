package cn.rally.service;

import cn.rally.component.RedisRateLimiter;
import cn.rally.component.batch.ReservationBatchCoordinator;
import cn.rally.repository.ReservationRepository;
import cn.rally.vo.ReservationView;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class ReservationService {
    private final ReservationRepository repository;
    private final ReservationBatchCoordinator queue;
    private final ReservationTransactionService transactions;
    private final Optional<RedisRateLimiter> limiter;

    public ReservationService(ReservationRepository repository, ReservationBatchCoordinator queue, ReservationTransactionService transactions, Optional<RedisRateLimiter> limiter) {
        this.repository=repository;
        this.queue=queue;
        this.transactions=transactions;
        this.limiter=limiter;
    }

    public List<ReservationView> list(long user) { return repository.findByUser(user); }

    public void reserve(long user,long lesson) {
        limiter.ifPresent(l->l.limit(user));
        queue.reserve(user,lesson);
    }

    public void change(long user,long id,boolean confirm) { transactions.change(user,id,confirm); }
}
