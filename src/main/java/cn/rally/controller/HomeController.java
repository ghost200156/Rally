package cn.rally.controller;

import cn.rally.service.HomeService;
import cn.rally.vo.HomeView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class HomeController {
    private final HomeService home;

    public HomeController(HomeService home) {
        this.home=home;
    }

    @GetMapping("/home")
    HomeView home(@ModelAttribute("uid") long user,@RequestParam(defaultValue="121.4737") double lng,
                @RequestParam(defaultValue="31.2304") double lat) {
        return home.load(user,lng,lat);
    }
}
