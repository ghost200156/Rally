package cn.rally;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
class Bookings {
    private final JdbcTemplate db;
    private final LessonMapper lessons;
    private final org.springframework.context.ApplicationEventPublisher events;
    Bookings(JdbcTemplate db,LessonMapper lessons,org.springframework.context.ApplicationEventPublisher events) {
        this.db=db; this.lessons=lessons; this.events=events;
    }

    // Every change takes the lesson lock first, including timeout and standby promotion.
    public Set<Long> reserveBatch(long lesson,List<Long> users) {
        var slot=lessons.lockForReservation(lesson);
        if(slot==null) throw new ResponseStatusException(NOT_FOUND);
        long start=slot.starts();
        var pending=new LinkedHashSet<>(users);
        String ids=String.join(",",Collections.nCopies(pending.size(),"?"));
        var locked=db.queryForList("SELECT id FROM athlete WHERE id IN ("+ids+") ORDER BY id FOR UPDATE",
                Long.class,pending.toArray());
        if(locked.size()!=pending.size()) throw new ResponseStatusException(NOT_FOUND);
        long now=System.currentTimeMillis();
        if(start<=now) throw new ResponseStatusException(CONFLICT,"课程已开始");
        boolean expired=releaseExpired(lesson,start,now);

        var conflicts=new HashSet<Long>();
        var args=new ArrayList<Object>();
        args.add(lesson);
        args.addAll(pending);
        args.add(now);
        args.add(now);
        db.query("""
                SELECT b.athlete_id,b.lesson_id FROM booking b JOIN lesson l ON b.lesson_id=l.id
                JOIN lesson target ON target.id=?
                WHERE b.athlete_id IN (%s) AND b.active=1
                  AND (b.lesson_id=target.id OR (
                    (b.deadline IS NULL OR b.deadline>?)
                    AND (b.state<>'WAITING' OR l.starts>?)
                    AND l.starts < target.starts+target.minutes*60000
                    AND target.starts < l.starts+l.minutes*60000))
                """.formatted(ids),rs->{
            long user=rs.getLong(1);
            pending.remove(user);
            if(rs.getLong(2)!=lesson) conflicts.add(user);
        },args.toArray());
        if(pending.isEmpty()) return conflicts;

        // The lesson lock protects both this capacity snapshot and the FIFO queue.
        // A sold-out lesson cannot gain seats under our lock unless we just released holds.
        int available=slot.remaining()==0 && !expired ? 0 : db.queryForObject("""
            SELECT CASE WHEN remaining=0 OR EXISTS(
                SELECT 1 FROM booking WHERE lesson_id=l.id AND active=1 AND state='WAITING')
                THEN 0 ELSE LEAST(remaining,capacity-CAST((
                    SELECT COUNT(*) FROM booking WHERE lesson_id=l.id AND active=1
                    AND state IN ('HELD','CONFIRMED')) AS DECIMAL(20,0))) END
            FROM lesson l WHERE id=?
            """,Integer.class,lesson);
        int held=Math.min(pending.size(),Math.max(0,available));
        if(held>0 && db.update("UPDATE lesson SET remaining=remaining-? WHERE id=? AND remaining>=?",
                held,lesson,held)!=1) throw new IllegalStateException("名额异常");

        long deadline=Math.min(start,now+300000);
        args.clear();
        int i=0;
        for(long user:pending) {
            boolean seat=i++<held;
            args.add(user);
            args.add(lesson);
            args.add(seat?"HELD":"WAITING");
            args.add(seat?deadline:null);
        }
        String values=String.join(",",Collections.nCopies(pending.size(),"(?,?,?,1,?)"));
        db.update("INSERT INTO booking(athlete_id,lesson_id,state,active,deadline) VALUES "+values,args.toArray());
        // One expiry event sweeps all holds with this lesson and deadline.
        if(held>0) schedule(lesson,deadline);
        return conflicts;
    }

    private void schedule(long lesson,long deadline) {
        db.update("INSERT INTO dispatch(kind,ref_id,due) VALUES('expire',?,?)",lesson,deadline);
    }

    public void change(long user,long id,boolean confirm) {
        var ids=db.queryForList("SELECT lesson_id FROM booking WHERE id=? AND athlete_id=?",Long.class,id,user);
        if(ids.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
        long lesson=ids.get(0);
        long start=lessons.lock(lesson);
        long now=System.currentTimeMillis();
        var row=db.queryForMap("SELECT state,deadline FROM booking WHERE id=?",id);
        String state=(String)row.get("state");
        if(state.equals("CANCELLED")) return;
        boolean late=state.equals("HELD") && (long)row.get("deadline")<=now;
        if(confirm && !late) {
            if(state.equals("WAITING")) throw new ResponseStatusException(CONFLICT,"还在候补中");
            db.update("UPDATE booking SET state='CONFIRMED',deadline=NULL WHERE id=? AND state='HELD'",id);
        } else {
            if(start<=now && !late) throw new ResponseStatusException(CONFLICT,"课程已开始");
            cancel(id,lesson,start,now,state.equals("WAITING"));
        }
    }

    public void expire(long lesson) {
        Long start=lessons.lock(lesson);
        if(start==null) return;
        long now=System.currentTimeMillis();
        releaseExpired(lesson,start,now);
    }

    private boolean releaseExpired(long lesson,long start,long now) {
        var expired=db.queryForList("SELECT id FROM booking WHERE lesson_id=? AND state='HELD' AND deadline<=?",
                Long.class,lesson,now);
        for(long id:expired) cancel(id,lesson,start,now,false);
        if(start<=now) db.update("UPDATE booking SET state='CANCELLED',active=NULL WHERE lesson_id=? AND state='WAITING'",lesson);
        return !expired.isEmpty();
    }

    // Called under the lesson lock. Never discard an existing reservation to repair drift.
    public void reconcile(long lesson) {
        Long start=lessons.lock(lesson);
        if(start==null) return;
        long now=System.currentTimeMillis();
        int expected=db.queryForObject("""
            SELECT capacity-(SELECT count(*) FROM booking
                WHERE lesson_id=? AND active=1 AND state IN ('HELD','CONFIRMED'))
            FROM lesson WHERE id=?
            """,Integer.class,lesson,lesson);
        var log=org.slf4j.LoggerFactory.getLogger(Bookings.class);
        if(expected<0) {
            log.error("Inventory exceeds capacity lesson={} excess={}",lesson,-expected);
            return;
        }
        int changed=db.update("UPDATE lesson SET remaining=? WHERE id=? AND remaining<>?",expected,lesson,expected);
        if(changed>0) log.warn("Reconciled lesson={} remaining={}",lesson,expected);
        if(start>now && expected>0) {
            for(long id:db.queryForList("""
                SELECT id FROM booking WHERE lesson_id=? AND active=1 AND state='WAITING'
                ORDER BY id LIMIT ?
                """,Long.class,lesson,expected)) {
                if(lessons.take(lesson)!=1) throw new IllegalStateException("名额异常");
                promote(id,lesson,start,now);
            }
        }
    }

    private void cancel(long id,long lesson,long start,long now,boolean waiting) {
        int changed=db.update("UPDATE booking SET state='CANCELLED',active=NULL,deadline=NULL WHERE id=? AND active=1",id);
        if(changed==0 || waiting) return;
        var next=db.queryForList("SELECT id FROM booking WHERE lesson_id=? AND state='WAITING' ORDER BY id LIMIT 1",Long.class,lesson);
        if(next.isEmpty() || start<=now) {
            if(lessons.release(lesson)!=1) throw new IllegalStateException("名额异常");
        } else promote(next.get(0),lesson,start,now);
    }

    private void promote(long id,long lesson,long start,long now) {
        long until=Math.min(start,now+300000);
        db.update("UPDATE booking SET state='HELD',deadline=? WHERE id=?",until,id);
        schedule(lesson,until);
        long athlete=db.queryForObject("SELECT athlete_id FROM booking WHERE id=?",Long.class,id);
        events.publishEvent(new SeatUpdates.Promotion(athlete));
    }
}
