package cn.rally.repository;

import cn.rally.dto.AccountRequest;
import java.util.Locale;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {
    private final JdbcTemplate db;

    public AccountRepository(JdbcTemplate db) {
        this.db=db;
    }

    public Optional<Long> resolve(String token) {
        if(token.isEmpty()) return Optional.empty();
        return db.queryForList("SELECT id FROM athlete WHERE token=? AND expires>?",Long.class,token,System.currentTimeMillis())
                .stream().findFirst();
    }

    public long createGuest(String next) {
        var key=new GeneratedKeyHolder();
        db.update(c->{
            var p=c.prepareStatement("INSERT INTO athlete(nickname,token,expires) VALUES(?,?,?)",new String[]{"id"});
            p.setString(1,"跃友 "+next.substring(0,4).toUpperCase(Locale.ROOT));
            p.setString(2,next); p.setLong(3,System.currentTimeMillis()+604800000L);
            return p;
        },key);
        return key.getKey().longValue();
    }

    public void logout(long user) {
        db.update("UPDATE athlete SET token=NULL,expires=NULL WHERE id=?",user);
    }

    public boolean register(long user,AccountRequest account,String hash,String token,long expiry) {
        return db.update("UPDATE athlete SET phone=?,password_hash=?,nickname=?,token=?,expires=? WHERE id=? AND phone IS NULL",
                account.phone(),hash,account.name().strip(),token,expiry,user)==1;
    }

    public Optional<String> password(String phone) {
        return db.queryForList("SELECT password_hash FROM athlete WHERE phone=?",String.class,phone).stream().findFirst();
    }

    public void login(String phone,String token,long expiry) {
        db.update("UPDATE athlete SET token=?,expires=? WHERE phone=?",token,expiry,phone);
    }
}
