package cn.rally.controller;

import cn.rally.service.AccountService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.server.ResponseStatusException;

@ControllerAdvice(basePackages="cn.rally.controller")
public class SessionAdvice {
    private final AccountService accounts;

    public SessionAdvice(AccountService accounts) {
        this.accounts=accounts;
    }

    @ModelAttribute("uid")
    long identity(@CookieValue(value="rally",defaultValue="") String token,HttpServletResponse response,HttpServletRequest request) {
        if(!request.getMethod().equals("GET") && !"1".equals(request.getHeader("X-Rally")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var user=accounts.resolve(token);
        if(user.isPresent()) return user.get();
        if(!request.getMethod().equals("GET") || request.getServletPath().equals("/api/updates"))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"请刷新页面");
        String next=UUID.randomUUID().toString();
        long id=accounts.createGuest(next);
        cookie(request,response,next,false);
        return id;
    }

    static void cookie(HttpServletRequest request,HttpServletResponse response,String token,boolean logout) {
        response.addHeader("Set-Cookie",ResponseCookie.from("rally",token).httpOnly(true).secure(request.isSecure())
                .path("/api").sameSite("Strict").maxAge(logout?Duration.ZERO:Duration.ofDays(7)).build().toString());
    }
}
