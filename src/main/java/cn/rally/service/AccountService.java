package cn.rally.service;

import cn.rally.dto.AccountRequest;
import cn.rally.repository.AccountRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountService {
    private final AccountRepository accounts;

    public AccountService(AccountRepository accounts) {
        this.accounts=accounts;
    }

    private final BCryptPasswordEncoder encoder=new BCryptPasswordEncoder();

    public Optional<Long> resolve(String token) { return accounts.resolve(token); }

    public long createGuest(String token) { return accounts.createGuest(token); }

    public String authenticate(long user,String action,AccountRequest account) {
        String token=UUID.randomUUID().toString();
        long expiry=System.currentTimeMillis()+604800000L;
        if(action.equals("logout")) {
            accounts.logout(user);
        } else {
            if(account.phone()==null || !account.phone().matches("1[3-9][0-9]{9}") || account.password()==null ||
                    account.password().length()<8 || account.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            if(action.equals("register")) {
                if(account.name()==null || account.name().isBlank() || account.name().length()>16)
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                try {
                    if(!accounts.register(user,account,encoder.encode(account.password()),token,expiry)) throw new ResponseStatusException(HttpStatus.CONFLICT);
                } catch(DuplicateKeyException ex) { throw new ResponseStatusException(HttpStatus.CONFLICT); }
            } else {
                var hash=accounts.password(account.phone());
                if(hash.isEmpty() || !encoder.matches(account.password(),hash.get()))
                    throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
                accounts.login(account.phone(),token,expiry);
            }
        }
        return token;
    }
}
