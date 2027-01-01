package cn.rally;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.dao.DuplicateKeyException;
import java.time.*;
import java.util.*;
import jakarta.servlet.http.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class Api {
    final JdbcTemplate db;
    final Community community;
    final LessonMapper lessons;
    final Bookings bookings;
    final SeatUpdates updates;
    final ReservationQueue reservations;
    final Optional<Accelerator> cluster;
    Api(JdbcTemplate db,Community community,LessonMapper lessons,Bookings bookings,Optional<Accelerator> cluster,SeatUpdates updates,ReservationQueue reservations) {
        this.reservations=reservations;
        this.updates=updates;
        this.db=db; this.community=community; this.lessons=lessons; this.bookings=bookings; this.cluster=cluster;
    }

    @ModelAttribute("uid")
    long identity(@CookieValue(value="rally",defaultValue="") String token,HttpServletResponse response,HttpServletRequest request) {
        if(!request.getMethod().equals("GET") && !"1".equals(request.getHeader("X-Rally")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(!token.isEmpty()) {
            var ids=db.queryForList("SELECT id FROM athlete WHERE token=? AND expires>?",Long.class,token,System.currentTimeMillis());
            if(!ids.isEmpty()) return ids.get(0);
        }
        if(!request.getMethod().equals("GET") || request.getServletPath().equals("/api/updates"))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"请刷新页面");
        String next=UUID.randomUUID().toString();
        var key=new GeneratedKeyHolder();
        db.update(c->{
            var p=c.prepareStatement("INSERT INTO athlete(nickname,token,expires) VALUES(?,?,?)",new String[]{"id"});
            p.setString(1,"跃友 "+next.substring(0,4).toUpperCase(Locale.ROOT));
            p.setString(2,next); p.setLong(3,System.currentTimeMillis()+604800000L);
            return p;
        },key);
        response.addHeader("Set-Cookie",ResponseCookie.from("rally",next).httpOnly(true).secure(request.isSecure())
                .path("/api").sameSite("Strict").maxAge(Duration.ofDays(7)).build().toString());
        return key.getKey().longValue();
    }

    private final BCryptPasswordEncoder encoder=new BCryptPasswordEncoder();
    record Account(String phone,String password,String name) {}

    @PostMapping("/auth/{action:login|register|logout}")
    void auth(@ModelAttribute("uid") long user,@PathVariable String action,@RequestBody Account account,
              HttpServletRequest request,HttpServletResponse response) {
        String token=UUID.randomUUID().toString();
        long expiry=System.currentTimeMillis()+604800000L;
        if(action.equals("logout")) {
            db.update("UPDATE athlete SET token=NULL,expires=NULL WHERE id=?",user);
        } else {
            if(account.phone()==null || !account.phone().matches("1[3-9][0-9]{9}") || account.password()==null ||
                    account.password().length()<8 || account.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            if(action.equals("register")) {
                if(account.name()==null || account.name().isBlank() || account.name().length()>16)
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                try {
                    int changed=db.update("UPDATE athlete SET phone=?,password_hash=?,nickname=?,token=?,expires=? WHERE id=? AND phone IS NULL",
                            account.phone(),encoder.encode(account.password()),account.name().strip(),token,expiry,user);
                    if(changed==0) throw new ResponseStatusException(HttpStatus.CONFLICT);
                } catch(DuplicateKeyException ex) { throw new ResponseStatusException(HttpStatus.CONFLICT); }
            } else {
                var hashes=db.queryForList("SELECT password_hash FROM athlete WHERE phone=?",String.class,account.phone());
                if(hashes.isEmpty() || !encoder.matches(account.password(),hashes.get(0)))
                    throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
                db.update("UPDATE athlete SET token=?,expires=? WHERE phone=?",token,expiry,account.phone());
            }
        }
        response.addHeader("Set-Cookie",ResponseCookie.from("rally",token).httpOnly(true).secure(request.isSecure())
                .path("/api").sameSite("Strict").maxAge(action.equals("logout")?Duration.ZERO:Duration.ofDays(7)).build().toString());
    }

    @GetMapping("/home")
    Object home(@ModelAttribute("uid") long user,@RequestParam(defaultValue="121.4737") double lng,
                @RequestParam(defaultValue="31.2304") double lat) {
        if(!Double.isFinite(lng)||!Double.isFinite(lat)||Math.abs(lng)>180||Math.abs(lat)>85)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var today=LocalDate.now(Community.ZONE);
        var dates=db.queryForList("SELECT day_key FROM punch WHERE athlete_id=? AND day_key>=?",java.sql.Date.class,user,today.minusDays(30));
        var venues=cluster.map(a->a.venues(lng,lat)).orElseGet(()->db.queryForList("SELECT * FROM venue"));
        return Map.of("registered",db.queryForObject("SELECT phone IS NOT NULL FROM athlete WHERE id=?",Boolean.class,user),"user",user,"name",db.queryForObject("SELECT nickname FROM athlete WHERE id=?",String.class,user),
                "today",today.toString(),"days",dates.stream().map(Object::toString).toList(),
                "lessons",lessons.list(),"venues",venues,"now",System.currentTimeMillis(),
                "bookings",myBookings(user));
    }

    @GetMapping(value="/updates", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    org.springframework.web.servlet.mvc.method.annotation.SseEmitter subscribe(@ModelAttribute("uid") long user)
            throws java.io.IOException {
        return updates.connect(user);
    }

    @GetMapping("/bookings")
    List<Map<String,Object>> myBookings(@ModelAttribute("uid") long user) {
        return db.queryForList("""
                   SELECT b.id,b.lesson_id,b.state,b.deadline,
                   (SELECT count(*) FROM booking w WHERE w.lesson_id=b.lesson_id AND w.state='WAITING' AND w.id<=b.id) position_no
                   FROM booking b WHERE b.athlete_id=? AND b.active=1 ORDER BY b.id DESC
                """,user);
    }

    @PostMapping("/reserve/{lesson}")
    void reserve(@ModelAttribute("uid") long user,@PathVariable long lesson) {
        cluster.ifPresent(a->a.limit(user));
        reservations.reserve(user,lesson);
    }

    @PostMapping("/bookings/{id}/{action:confirm|cancel}")
    void change(@ModelAttribute("uid") long user,@PathVariable long id,@PathVariable String action) {
        bookings.change(user,id,action.equals("confirm"));
    }

    @PostMapping("/{kind:follow|like|punch}/{id}")
    void mark(@ModelAttribute("uid") long user,@PathVariable String kind,@PathVariable long id,
              @RequestParam(defaultValue="true") boolean on) {
        community.mark(user,kind,id,on);
        cluster.ifPresent(a->a.changed(user,kind));
    }

    record Draft(String body,int photo) {}
    @PostMapping("/notes")
    void publish(@ModelAttribute("uid") long user,@RequestBody Draft draft) {
        community.publish(user,draft.body,draft.photo);
    }

    @GetMapping("/notes")
    Object feed(@ModelAttribute("uid") long user,@RequestParam(defaultValue="9223372036854775807") long before,
                @RequestParam(defaultValue="false") boolean only) {
        if(only && before==Long.MAX_VALUE && cluster.isPresent()) return cluster.get().firstPage(user);
        return community.feed(user,before,only);
    }
}
