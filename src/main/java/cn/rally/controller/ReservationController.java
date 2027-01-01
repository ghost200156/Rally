package cn.rally.controller;

import cn.rally.service.ReservationService;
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
    void reserve(@ModelAttribute("uid") long user,@PathVariable long lesson) {
        service.reserve(user,lesson);
    }

    @PostMapping("/bookings/{id}/{action:confirm|cancel}")
    void change(@ModelAttribute("uid") long user,@PathVariable long id,@PathVariable String action) {
        service.change(user,id,action.equals("confirm"));
    }
}
