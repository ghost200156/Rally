package cn.rally.controller;

import cn.rally.annotation.RateLimit;
import cn.rally.service.ReservationService;
import cn.rally.service.AsyncReservationService.Ticket;
import org.springframework.http.ResponseEntity;
import cn.rally.vo.ReservationView;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ReservationController {
    private final ReservationService service;

    public ReservationController(ReservationService service) {
        this.service=service;
    }

    @GetMapping("/bookings")
    List<ReservationView> myBookings(@ModelAttribute("uid") long user) {
        return service.list(user);
    }

    @PostMapping("/reserve/{lesson}")
    @RateLimit(scope="reserve",windowMs=1000,perUser=5,perIp=120)
    public ResponseEntity<Ticket> reserve(@ModelAttribute("uid") long user,@PathVariable long lesson) {
        var ticket=service.reserve(user,lesson);
        if(ticket==null || ticket.requestId()==null) return ResponseEntity.ok(ticket);
        return ResponseEntity.accepted().body(ticket);
    }

    @GetMapping("/reserve/result/{id}")
    java.util.Map<String,String> result(@ModelAttribute("uid") long user,@PathVariable java.util.UUID id) {
        return java.util.Map.of("status",service.result(user,id));
    }

    @PostMapping("/bookings/{id}/{action:confirm|cancel}")
    void change(@ModelAttribute("uid") long user,@PathVariable long id,@PathVariable String action) {
        service.change(user,id,action.equals("confirm"));
    }
}
