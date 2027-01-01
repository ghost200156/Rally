package cn.rally.vo;

import cn.rally.entity.Course;
import java.util.List;

public record HomeView(boolean registered, long user, String name, String today, List<String> days,
        List<Course> lessons, List<VenueView> venues,
        long now, List<ReservationView> bookings) {}
