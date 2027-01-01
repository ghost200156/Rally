package cn.rally;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
class Community {
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    private final JdbcTemplate db;
    Community(JdbcTemplate db) { this.db=db; }

    @Transactional
    public void publish(long user,String body,int photo) {
        if(body==null || body.isBlank() || body.length()>360 || photo<0 || photo>13)
            throw new ResponseStatusException(BAD_REQUEST);
        var key=new GeneratedKeyHolder();
        db.update(c->{
            var p=c.prepareStatement("INSERT INTO note(athlete_id,body,photo,created) VALUES(?,?,?,?)",new String[]{"id"});
            p.setLong(1,user); p.setString(2,body.strip()); p.setInt(3,photo); p.setLong(4,System.currentTimeMillis());
            return p;
        },key);
        db.update("INSERT INTO dispatch(kind,ref_id,due) VALUES('note',?,0)",key.getKey().longValue());
    }

    @Transactional
    public void mark(long user,String kind,long id,boolean on) {
        db.queryForObject("SELECT id FROM athlete WHERE id=? FOR UPDATE",Long.class,user);
        if(kind.equals("punch")) {
            db.update("INSERT IGNORE INTO punch VALUES(?,?)",user,LocalDate.now(ZONE));
        } else if(kind.equals("follow") && user!=id) {
            if(on) db.update("INSERT IGNORE INTO following SELECT ?,id FROM athlete WHERE id=?",user,id);
            else db.update("DELETE FROM following WHERE athlete_id=? AND author=?",user,id);
        } else if(kind.equals("like")) {
            if(on) db.update("INSERT IGNORE INTO applause SELECT ?,id FROM note WHERE id=?",user,id);
            else db.update("DELETE FROM applause WHERE athlete_id=? AND note_id=?",user,id);
        } else throw new ResponseStatusException(BAD_REQUEST);
    }

    List<Map<String,Object>> feed(long user,long before,boolean only) {
        return select(user,"n.id<?",List.of(before),only);
    }

    List<Map<String,Object>> pageByIds(long user,Set<String> ids) {
        return select(user,"n.id IN ("+String.join(",",Collections.nCopies(ids.size(),"?"))+")",ids,true);
    }

    private List<Map<String,Object>> select(long user,String condition,Collection<?> values,boolean only) {
        var params=new ArrayList<Object>(List.of(user,user));
        params.addAll(values);
        params.add(only?1:0);
        params.add(user);
        return db.queryForList("""
            SELECT n.id,n.body,n.photo,n.created,n.athlete_id,a.nickname,
             (SELECT count(*) FROM applause p WHERE p.note_id=n.id) cheers,
             (SELECT count(*) FROM applause p WHERE p.note_id=n.id AND p.athlete_id=?) liked,
             (SELECT count(*) FROM following f WHERE f.athlete_id=? AND f.author=n.athlete_id) followed
            FROM note n JOIN athlete a ON n.athlete_id=a.id
            WHERE %s AND (?=0 OR EXISTS(SELECT 1 FROM following f WHERE f.athlete_id=? AND f.author=n.athlete_id))
            ORDER BY n.id DESC LIMIT 10
            """.formatted(condition),params.toArray());
    }
}
