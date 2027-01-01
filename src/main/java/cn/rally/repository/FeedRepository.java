package cn.rally.repository;

import cn.rally.vo.FeedView;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class FeedRepository {
    private final JdbcTemplate db;

    public FeedRepository(JdbcTemplate db) {
        this.db=db;
    }

    public List<FeedView> feed(long user,long before,boolean only) {
        return select(user,"n.id<?",List.of(before),only);
    }

    public List<FeedView> pageByIds(long user,Set<String> ids) {
        return select(user,"n.id IN ("+String.join(",",Collections.nCopies(ids.size(),"?"))+")",ids,true);
    }

    private List<FeedView> select(long user,String condition,Collection<?> values,boolean only) {
        var params=new ArrayList<Object>(List.of(user,user));
        params.addAll(values);
        params.add(only?1:0);
        params.add(user);
        return db.query("""
            SELECT n.id,n.body,n.photo,n.created,n.athlete_id,a.nickname,
             (SELECT count(*) FROM applause p WHERE p.note_id=n.id) cheers,
             (SELECT count(*) FROM applause p WHERE p.note_id=n.id AND p.athlete_id=?) liked,
             (SELECT count(*) FROM following f WHERE f.athlete_id=? AND f.author=n.athlete_id) followed
            FROM note n JOIN athlete a ON n.athlete_id=a.id
            WHERE %s AND (?=0 OR EXISTS(SELECT 1 FROM following f WHERE f.athlete_id=? AND f.author=n.athlete_id))
            ORDER BY n.id DESC LIMIT 10
            """.formatted(condition),(rs,i)->new FeedView(rs.getLong("id"),rs.getString("body"),
                    rs.getInt("photo"),rs.getLong("created"),rs.getLong("athlete_id"),rs.getString("nickname"),
                    rs.getLong("cheers"),rs.getInt("liked"),rs.getInt("followed")),params.toArray());
    }

    public void publish(long user,String body,int photo) {
        var key=new GeneratedKeyHolder();
        db.update(c->{
            var p=c.prepareStatement("INSERT INTO note(athlete_id,body,photo,created) VALUES(?,?,?,?)",new String[]{"id"});
            p.setLong(1,user); p.setString(2,body.strip()); p.setInt(3,photo); p.setLong(4,System.currentTimeMillis());
            return p;
        },key);
        db.update("INSERT INTO dispatch(kind,ref_id,due) VALUES('note',?,0)",key.getKey().longValue());
    }

    public List<Long> followers(long note,long cursor) {
        return db.queryForList("""
                SELECT f.athlete_id FROM following f JOIN note n ON n.athlete_id=f.author
                WHERE n.id=? AND f.athlete_id>? ORDER BY f.athlete_id LIMIT 500
                """,Long.class,note,cursor);
    }

    public void lockUser(long user) {
        db.queryForObject("SELECT id FROM athlete WHERE id=? FOR UPDATE",Long.class,user);
    }

    public void punch(long user,LocalDate day) {
        db.update("INSERT IGNORE INTO punch VALUES(?,?)",user,day);
    }

    public void follow(long user,long id,boolean on) {
        if(on) db.update("INSERT IGNORE INTO following SELECT ?,id FROM athlete WHERE id=?",user,id);
        else db.update("DELETE FROM following WHERE athlete_id=? AND author=?",user,id);
    }

    public void like(long user,long id,boolean on) {
        if(on) db.update("INSERT IGNORE INTO applause SELECT ?,id FROM note WHERE id=?",user,id);
        else db.update("DELETE FROM applause WHERE athlete_id=? AND note_id=?",user,id);
    }
}
