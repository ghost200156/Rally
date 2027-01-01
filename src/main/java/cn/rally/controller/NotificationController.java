package cn.rally.controller;

import cn.rally.notification.SeatNotificationService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class NotificationController {
    private final SeatNotificationService updates;

    public NotificationController(SeatNotificationService updates) {
        this.updates=updates;
    }

    @GetMapping(value="/updates", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    org.springframework.web.servlet.mvc.method.annotation.SseEmitter subscribe(@ModelAttribute("uid") long user)
            throws java.io.IOException {
        return updates.connect(user);
    }
}
