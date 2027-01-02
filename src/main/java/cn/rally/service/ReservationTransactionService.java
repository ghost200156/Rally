package cn.rally.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
public class ReservationTransactionService {
    private final JdbcTemplate db;
    private final boolean cluster;
    public ReservationTransactionService(JdbcTemplate db,org.springframework.core.env.Environment env) {
        this.db=db;
        this.cluster=env.matchesProfiles("cluster");
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public String create(String request,long user,long lesson) {
        // Claim the request in the same transaction as the order and stock update.
        if(db.update("INSERT IGNORE INTO reservation_result(request_id,athlete_id,lesson_id,outcome) VALUES(?,?,?,'PENDING')",
                request,user,lesson)==0)
            return db.queryForObject("SELECT outcome FROM reservation_result WHERE request_id=?",String.class,request);
        String result=place(user,lesson);
        db.update("UPDATE reservation_result SET outcome=? WHERE request_id=?",result,request);
        return result;
    }

    private String place(long user,long lesson) {
        var starts=db.queryForList("SELECT starts FROM lesson WHERE id=? FOR UPDATE",Long.class,lesson);
        long now=System.currentTimeMillis();
        if(starts.isEmpty() || starts.get(0)<=now) return "CLOSED";
        if(!db.queryForList("SELECT id FROM booking WHERE lesson_id=? AND athlete_id=? AND active=1",
                Long.class,lesson,user).isEmpty()) return "BOOKED";
        if(db.update("UPDATE lesson SET remaining=remaining-1 WHERE id=? AND remaining>0",lesson)==0) return "FULL";
        long deadline=Math.min(starts.get(0),now+300000);
        db.update("INSERT INTO booking(athlete_id,lesson_id,state,active,deadline) VALUES(?,?,'UNPAID',1,?)",
                user,lesson,deadline);
        if(cluster) db.update("INSERT INTO dispatch(kind,ref_id,due) SELECT 'close',id,deadline FROM booking WHERE lesson_id=? AND athlete_id=? AND active=1",
                lesson,user);
        return "BOOKED";
    }

    @Transactional
    public void change(long user,long id,boolean pay) {
        String status=db.queryForList("SELECT state FROM booking WHERE id=? AND athlete_id=?",String.class,id,user)
                .stream().findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        if(pay) {
            if(status.equals("PAID")) return;
            if(db.update("UPDATE booking SET state='PAID',deadline=NULL WHERE id=? AND state='UNPAID' AND deadline>?",
                    id,System.currentTimeMillis())==0) throw new ResponseStatusException(CONFLICT);
        } else if(!status.equals("CLOSED") && !close(id,false)) throw new ResponseStatusException(CONFLICT);
    }

    @Transactional
    public void expire(long id) { close(id,true); }

    private boolean close(long id,boolean expired) {
        String sql="UPDATE booking SET state='CLOSED',active=NULL,deadline=NULL WHERE id=? AND state='UNPAID'";
        int changed=expired?db.update(sql+" AND deadline<=?",id,System.currentTimeMillis()):db.update(sql,id);
        if(changed==0) return false;
        long lesson=db.queryForObject("SELECT lesson_id FROM booking WHERE id=?",Long.class,id);
        if(db.update("UPDATE lesson SET remaining=remaining+1 WHERE id=? AND remaining<capacity",lesson)!=1)
            throw new IllegalStateException("Invalid course inventory");
        if(cluster) db.update("INSERT INTO dispatch(kind,ref_id,due) VALUES('stock',?,0)",lesson);
        return true;
    }
}
