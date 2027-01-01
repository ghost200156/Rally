package cn.rally.service;

import cn.rally.enums.ReservationStatus;
import cn.rally.mapper.CourseMapper;
import cn.rally.notification.SeatNotificationService;
import cn.rally.repository.ReservationRepository;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class ReservationTransactionService {
    private final ReservationRepository repository;
    private final CourseMapper lessons;
    private final org.springframework.context.ApplicationEventPublisher events;
    ReservationTransactionService(ReservationRepository repository,CourseMapper lessons,org.springframework.context.ApplicationEventPublisher events) {
        this.repository=repository; this.lessons=lessons; this.events=events;
    }

    // Every change takes the lesson lock first, including timeout and standby promotion.
    public Set<Long> reserveBatch(long lesson,List<Long> users) {
        return reserveBatch(lesson,users,new HashSet<>(users));
    }

    public Set<Long> reserveBatch(long lesson,List<Long> users,Set<Long> reserved) {
        var slot=lessons.lockForReservation(lesson);
        if(slot==null) throw new ResponseStatusException(NOT_FOUND);
        long start=slot.starts();
        var pending=new LinkedHashSet<>(users);
        if(repository.lockUsers(pending)!=pending.size()) throw new ResponseStatusException(NOT_FOUND);
        long now=System.currentTimeMillis();
        if(start<=now) throw new ResponseStatusException(CONFLICT,"课程已开始");
        boolean expired=releaseExpired(lesson,start,now);

        var conflicts=new HashSet<Long>();
        for(var existing:repository.overlapping(lesson,pending,now)) {
            pending.remove(existing.user());
            if(existing.lesson()!=lesson) conflicts.add(existing.user());
        }
        if(pending.isEmpty()) return conflicts;

        // The lesson lock protects both this capacity snapshot and the FIFO queue.
        // A sold-out lesson cannot gain seats under our lock unless we just released holds.
        int available=slot.remaining()==0 && !expired ? 0 : repository.available(lesson);
        // Only the pre-reserved prefix may directly take seats. If earlier requests
        // failed, fill spare seats from the waiting queue in the same transaction.
        int granted=(int)pending.stream().takeWhile(reserved::contains).count();
        int held=Math.min(granted,Math.max(0,available));
        if(held>0 && repository.deduct(held,lesson)!=1) throw new IllegalStateException("名额异常");

        long deadline=Math.min(start,now+300000);
        repository.insert(lesson,pending,held,deadline);
        // One expiry event sweeps all holds with this lesson and deadline.
        if(held>0) repository.schedule(lesson,deadline);
        if(held<available && held<pending.size()) {
            for(long id:repository.waiting(lesson,available-held)) {
                if(lessons.take(lesson)!=1) throw new IllegalStateException("名额异常");
                promote(id,lesson,start,now);
            }
        }
        return conflicts;
    }

    public record CalendarReleased(long user,long lesson) {}
    public record InventoryChanged(long lesson) {}

    public void change(long user,long id,boolean confirm) {
        var ids=repository.ownedLesson(id,user);
        if(ids.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
        long lesson=ids.get(0);
        long start=lessons.lock(lesson);
        long now=System.currentTimeMillis();
        var row=repository.status(id);
        var state=row.state();
        if(state==ReservationStatus.CANCELLED) return;
        boolean late=(state==ReservationStatus.HELD) && row.deadline()<=now;
        if(confirm && !late) {
            if(state==ReservationStatus.WAITING) throw new ResponseStatusException(CONFLICT,"还在候补中");
            repository.confirm(id);
        } else {
            if(start<=now && !late) throw new ResponseStatusException(CONFLICT,"课程已开始");
            cancel(id,lesson,start,now,(state==ReservationStatus.WAITING));
        }
    }

    public void expire(long lesson) {
        Long start=lessons.lock(lesson);
        if(start==null) return;
        long now=System.currentTimeMillis();
        releaseExpired(lesson,start,now);
    }

    private boolean releaseExpired(long lesson,long start,long now) {
        var expired=repository.expired(lesson,now);
        for(long id:expired) cancel(id,lesson,start,now,false);
        if(start<=now) {
            for(long user:repository.waitingUsers(lesson))
                events.publishEvent(new CalendarReleased(user,lesson));
            repository.closeWaiting(lesson);
        }
        return !expired.isEmpty();
    }

    // Called under the lesson lock. Never discard an existing reservation to repair drift.
    public void reconcile(long lesson) {
        Long start=lessons.lock(lesson);
        if(start==null) return;
        long now=System.currentTimeMillis();
        int expected=repository.expected(lesson);
        var log=org.slf4j.LoggerFactory.getLogger(ReservationTransactionService.class);
        if(expected<0) {
            log.error("Inventory exceeds capacity lesson={} excess={}",lesson,-expected);
            return;
        }
        int changed=repository.repair(expected,lesson);
        if(changed>0) events.publishEvent(new InventoryChanged(lesson));
        if(changed>0) log.warn("Reconciled lesson={} remaining={}",lesson,expected);
        if(start>now && expected>0) {
            for(long id:repository.waiting(lesson,expected)) {
                if(lessons.take(lesson)!=1) throw new IllegalStateException("名额异常");
                promote(id,lesson,start,now);
            }
        }
    }

    private void cancel(long id,long lesson,long start,long now,boolean waiting) {
        int changed=repository.cancel(id);
        if(changed==0) return;
        events.publishEvent(new CalendarReleased(repository.owner(id),lesson));
        events.publishEvent(new InventoryChanged(lesson));
        if(waiting) return;
        var next=repository.firstWaiting(lesson);
        if(next.isEmpty() || start<=now) {
            if(lessons.release(lesson)!=1) throw new IllegalStateException("名额异常");
        } else promote(next.get(0),lesson,start,now);
    }

    private void promote(long id,long lesson,long start,long now) {
        long until=Math.min(start,now+300000);
        repository.promote(until,id);
        events.publishEvent(new InventoryChanged(lesson));
        repository.schedule(lesson,until);
        long athlete=repository.owner(id);
        events.publishEvent(new SeatNotificationService.Promotion(athlete));
    }
}
