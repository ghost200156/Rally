package cn.rally.service;

import cn.rally.component.cache.VenueCache;
import cn.rally.mapper.CourseMapper;
import cn.rally.mapper.HomeMapper;
import cn.rally.repository.ReservationRepository;
import cn.rally.vo.HomeView;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class HomeService {
    private final HomeMapper mapper;
    private final CourseMapper lessons;
    private final ReservationRepository reservations;
    private final Optional<VenueCache> cache;

    public HomeService(HomeMapper mapper, CourseMapper lessons, ReservationRepository reservations, Optional<VenueCache> cache) {
        this.mapper=mapper;
        this.lessons=lessons;
        this.reservations=reservations;
        this.cache=cache;
    }

    public HomeView load(long user,double lng,double lat) {
        if(!Double.isFinite(lng)||!Double.isFinite(lat)||Math.abs(lng)>180||Math.abs(lat)>85)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var today=LocalDate.now(CommunityService.ZONE);
        var days=mapper.dates(user,today.minusDays(30)).stream().map(LocalDate::toString).toList();
        var venues=cache.map(c->c.venues(lng,lat)).orElseGet(mapper::venues);
        var profile=mapper.profile(user);
        return new HomeView(profile.registered(),user,profile.nickname(),today.toString(),days,
                lessons.list(),venues,System.currentTimeMillis(),reservations.findByUser(user));
    }
}
