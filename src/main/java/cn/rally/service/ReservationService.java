package cn.rally.service;

import cn.rally.enums.ReservationStatus;
import cn.rally.vo.ReservationView;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.CONFLICT;

@Service
public class ReservationService {
    private final JdbcTemplate db;
    private final ReservationTransactionService orders;
    private final Optional<AsyncReservationService> async;

    public ReservationService(JdbcTemplate db,ReservationTransactionService orders,Optional<AsyncReservationService> async) {
        this.db=db;
        this.orders=orders;
        this.async=async;
    }

    public List<ReservationView> list(long user) {
        return db.query("SELECT id,lesson_id,state,deadline FROM booking WHERE athlete_id=? AND active=1 ORDER BY id DESC",
                (r,i)->new ReservationView(r.getLong(1),r.getLong(2),ReservationStatus.valueOf(r.getString(3)),
                        r.getObject(4,Long.class),3900),user);
    }

    public AsyncReservationService.Ticket reserve(long user,long lesson) {
        if(async.isPresent()) return async.get().submit(user,lesson);
        String result=orders.create(UUID.randomUUID().toString(),user,lesson);
        if(!result.equals("BOOKED")) throw new ResponseStatusException(CONFLICT,result);
        return null;
    }

    public String result(long user,UUID id) {
        return db.queryForList("SELECT outcome FROM reservation_result WHERE athlete_id=? AND request_id=?",
                String.class,user,id.toString()).stream().findFirst().orElse("PENDING");
    }

    public void change(long user,long id,boolean pay) { orders.change(user,id,pay); }
}
