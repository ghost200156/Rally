package cn.rally.component.batch;

import cn.rally.service.ReservationTransactionService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.CONFLICT;

@Service
public class ReservationBatchCoordinator {
    private final int limit;
    private final Map<Long,Batch> tails=new HashMap<>();
    private final ReservationTransactionService bookings;

    ReservationBatchCoordinator(ReservationTransactionService bookings,@Value("${rally.reserve-batch-size:64}") int limit) {
        if(limit<1 || limit>64) throw new IllegalArgumentException("rally.reserve-batch-size must be 1..64");
        this.bookings=bookings;
        this.limit=limit;
    }

    private static class Batch {
        final List<Long> users=new ArrayList<>();
        final CompletableFuture<Void> ready=new CompletableFuture<>();
        final CompletableFuture<Set<Long>> conflicts=new CompletableFuture<>();
        Batch next;
    }

    // The first caller runs immediately. Only batch requests already waiting for a turn.
    public void reserve(long user,long lesson) {
        Batch batch;
        boolean leader;
        synchronized(tails) {
            Batch tail=tails.get(lesson);
            leader=tail==null || tail.ready.isDone() || tail.users.size()>=limit;
            if(leader) {
                batch=new Batch();
                tails.put(lesson,batch);
                if(tail==null) batch.ready.complete(null);
                else tail.next=batch;
            } else batch=tail;
            batch.users.add(user);
        }
        if(leader) {
            batch.ready.join();
            try {
                batch.conflicts.complete(bookings.reserveBatch(lesson,batch.users));
            } catch(Throwable failure) {
                batch.conflicts.completeExceptionally(failure);
                throw failure;
            } finally {
                synchronized(tails) {
                    if(batch.next==null) tails.remove(lesson);
                    else batch.next.ready.complete(null);
                }
            }
        }
        try {
            if(batch.conflicts.join().contains(user))
                throw new ResponseStatusException(CONFLICT,"与已有预约或候补时间冲突");
        } catch(CompletionException failure) {
            if(failure.getCause() instanceof RuntimeException cause) throw cause;
            throw failure;
        }
    }
}
