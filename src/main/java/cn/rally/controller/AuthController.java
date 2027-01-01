package cn.rally.controller;

import cn.rally.dto.AccountRequest;
import cn.rally.service.AccountService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class AuthController {
    private final AccountService accounts;

    public AuthController(AccountService accounts) {
        this.accounts=accounts;
    }

    @PostMapping("/auth/{action:login|register|logout}")
    void auth(@ModelAttribute("uid") long user,@PathVariable String action,@RequestBody AccountRequest account,
              HttpServletRequest request,HttpServletResponse response) {
        String token=accounts.authenticate(user,action,account);
        SessionAdvice.cookie(request,response,token,action.equals("logout"));
    }
}
