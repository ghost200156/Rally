package cn.rally.repository;

import cn.rally.enums.ReservationStatus;
import cn.rally.vo.ReservationView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReservationRepository {
    private final JdbcTemplate db;

    public ReservationRepository(JdbcTemplate db) {
        this.db=db;
    }

    public List<ReservationView> findByUser(long user) {
        return db.query("""
                   SELECT b.id,b.lesson_id,b.state,b.deadline,
                   (SELECT count(*) FROM booking w WHERE w.lesson_id=b.lesson_id AND w.state='WAITING' AND w.id<=b.id) position_no
                   FROM booking b WHERE b.athlete_id=? AND b.active=1 ORDER BY b.id DESC
                """,(rs,i)->new ReservationView(rs.getLong("id"),rs.getLong("lesson_id"),
                ReservationStatus.valueOf(rs.getString("state")),rs.getObject("deadline",Long.class),
                rs.getLong("position_no")),user);
    }

    public int lockUsers(Set<Long> pending) {
        String ids=String.join(",",Collections.nCopies(pending.size(),"?"));
        var locked=db.queryForList("SELECT id FROM athlete WHERE id IN ("+ids+") ORDER BY id FOR UPDATE",
                Long.class,pending.toArray());
        return locked.size();
    }

    public record Existing(long user,long lesson) {}

    public List<Existing> overlapping(long lesson,Set<Long> pending,long now) {
        String ids=String.join(",",Collections.nCopies(pending.size(),"?"));
        var args=new ArrayList<Object>();
        args.add(lesson);
        args.addAll(pending);
        args.add(now);
        args.add(now);
        return db.query("""
                SELECT b.athlete_id,b.lesson_id FROM booking b JOIN lesson l ON b.lesson_id=l.id
                JOIN lesson target ON target.id=?
                WHERE b.athlete_id IN (%s) AND b.active=1
                  AND (b.lesson_id=target.id OR (
                    (b.deadline IS NULL OR b.deadline>?)
                    AND (b.state<>'WAITING' OR l.starts>?)
                    AND l.starts < target.starts+target.minutes*60000
                    AND target.starts < l.starts+l.minutes*60000))
                """.formatted(ids),(rs,i)->new Existing(rs.getLong(1),rs.getLong(2)),args.toArray());
    }

    public int available(long lesson) {
        return db.queryForObject("""
            SELECT CASE WHEN remaining=0 OR EXISTS(
                SELECT 1 FROM booking WHERE lesson_id=l.id AND active=1 AND state='WAITING')
                THEN 0 ELSE LEAST(remaining,capacity-CAST((
                    SELECT COUNT(*) FROM booking WHERE lesson_id=l.id AND active=1
                    AND state IN ('HELD','CONFIRMED')) AS DECIMAL(20,0))) END
            FROM lesson l WHERE id=?
            """,Integer.class,lesson);
    }

    public void insert(long lesson,Set<Long> pending,int held,long deadline) {
        var args=new ArrayList<Object>();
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
    }

    public record Status(ReservationStatus state,Long deadline) {}

    public Status status(long id) {
        return db.queryForObject("SELECT state,deadline FROM booking WHERE id=?",
                (rs,i)->new Status(ReservationStatus.valueOf(rs.getString(1)),rs.getObject(2,Long.class)),id);
    }

    public int deduct(int held,long lesson) {
        return db.update("UPDATE lesson SET remaining=remaining-? WHERE id=? AND remaining>=?",
                held,lesson,held);
    }

    public void schedule(long lesson,long deadline) {
        db.update("INSERT INTO dispatch(kind,ref_id,due) VALUES('expire',?,?)",lesson,deadline);
    }

    public List<Long> ownedLesson(long id,long user) {
        return db.queryForList("SELECT lesson_id FROM booking WHERE id=? AND athlete_id=?",Long.class,id,user);
    }

    public void confirm(long id) {
        db.update("UPDATE booking SET state='CONFIRMED',deadline=NULL WHERE id=? AND state='HELD'",id);
    }

    public List<Long> expired(long lesson,long now) {
        return db.queryForList("SELECT id FROM booking WHERE lesson_id=? AND state='HELD' AND deadline<=?",
                Long.class,lesson,now);
    }

    public List<Long> waitingUsers(long lesson) {
        return db.queryForList("SELECT athlete_id FROM booking WHERE lesson_id=? AND state='WAITING'",
                Long.class,lesson);
    }

    public void closeWaiting(long lesson) {
        db.update("UPDATE booking SET state='CANCELLED',active=NULL WHERE lesson_id=? AND state='WAITING'",lesson);
    }

    public int expected(long lesson) {
        return db.queryForObject("""
            SELECT capacity-(SELECT count(*) FROM booking
                WHERE lesson_id=? AND active=1 AND state IN ('HELD','CONFIRMED'))
            FROM lesson WHERE id=?
            """,Integer.class,lesson,lesson);
    }

    public int repair(int expected,long lesson) {
        return db.update("UPDATE lesson SET remaining=? WHERE id=? AND remaining<>?",expected,lesson,expected);
    }

    public List<Long> waiting(long lesson,int expected) {
        return db.queryForList("""
                SELECT id FROM booking WHERE lesson_id=? AND active=1 AND state='WAITING'
                ORDER BY id LIMIT ?
                """,Long.class,lesson,expected);
    }

    public int cancel(long id) {
        return db.update("UPDATE booking SET state='CANCELLED',active=NULL,deadline=NULL WHERE id=? AND active=1",id);
    }

    public List<Long> firstWaiting(long lesson) {
        return db.queryForList("SELECT id FROM booking WHERE lesson_id=? AND state='WAITING' ORDER BY id LIMIT 1",Long.class,lesson);
    }

    public void promote(long until,long id) {
        db.update("UPDATE booking SET state='HELD',deadline=? WHERE id=?",until,id);
    }

    public long owner(long id) {
        return db.queryForObject("SELECT athlete_id FROM booking WHERE id=?",Long.class,id);
    }
}
