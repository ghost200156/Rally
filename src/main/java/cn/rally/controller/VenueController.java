package cn.rally.controller;

import cn.rally.component.cache.VenueCache;
import cn.rally.mapper.HomeMapper;
import cn.rally.vo.VenueView;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/venues")
public class VenueController {
    private final HomeMapper mapper;
    private final Optional<VenueCache> cache;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final String token;

    public VenueController(HomeMapper mapper,Optional<VenueCache> cache,JdbcTemplate db,
            PlatformTransactionManager manager,@Value("${RALLY_ADMIN_TOKEN:}") String token) {
        this.mapper=mapper;
        this.cache=cache;
        this.db=db;
        this.tx=new TransactionTemplate(manager);
        this.token=token;
    }

    @GetMapping("/{id}")
    public VenueView detail(@PathVariable long id) {
        VenueView venue=cache.isPresent()?cache.get().detail(id):mapper.venue(id);
        if(venue==null) throw new ResponseStatusException(NOT_FOUND);
        return venue;
    }

    public record Edit(String name,String address) {}

    @PutMapping("/{id}")
    public void edit(@PathVariable long id,@RequestHeader("X-Admin-Token") String supplied,@RequestBody Edit edit) {
        if(token.isBlank() || !token.equals(supplied)) throw new ResponseStatusException(FORBIDDEN);
        if(edit.name()==null || edit.name().isBlank() || edit.name().length()>64 ||
                edit.address()==null || edit.address().isBlank() || edit.address().length()>100)
            throw new ResponseStatusException(BAD_REQUEST);
        tx.executeWithoutResult(s->{
            if(db.update("UPDATE venue SET name=?,address=? WHERE id=?",edit.name(),edit.address(),id)==0)
                throw new ResponseStatusException(NOT_FOUND);
            if(cache.isPresent()) db.update("INSERT INTO dispatch(kind,ref_id,due) VALUES('venue',?,?)",id,System.currentTimeMillis()+1000);
        });
        cache.ifPresent(c->{
            try { c.invalidate(""+id); }
            catch(RuntimeException ex) { org.slf4j.LoggerFactory.getLogger(getClass()).warn("Queued venue invalidation",ex); }
        });
    }
}
