package cn.rally.service;

import cn.rally.component.cache.FeedCache;
import cn.rally.repository.FeedRepository;
import cn.rally.vo.FeedView;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
public class CommunityService {
    public static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    private final FeedRepository feeds;
    private final Optional<FeedCache> cache;

    CommunityService(FeedRepository feeds,Optional<FeedCache> cache) {
        this.feeds=feeds;
        this.cache=cache;
    }

    @Transactional
    public void publish(long user,String body,int photo) {
        if(body==null || body.isBlank() || body.length()>360 || photo<0 || photo>13)
            throw new ResponseStatusException(BAD_REQUEST);
        feeds.publish(user,body,photo);
    }

    @Transactional
    public void mark(long user,String kind,long id,boolean on) {
        feeds.lockUser(user);
        if(kind.equals("punch")) feeds.punch(user,LocalDate.now(ZONE));
        else if(kind.equals("follow") && user!=id) feeds.follow(user,id,on);
        else if(kind.equals("like")) feeds.like(user,id,on);
        else throw new ResponseStatusException(BAD_REQUEST);
        if(cache.isPresent() && !kind.equals("like")) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { cache.get().changed(user,kind); }
            });
        }
    }

    public List<FeedView> feed(long user,long before,boolean only) {
        if(only && before==Long.MAX_VALUE && cache.isPresent()) return cache.get().firstPage(user);
        return feeds.feed(user,before,only);
    }

    public List<FeedView> pageByIds(long user,Set<String> ids) {
        return feeds.pageByIds(user,ids);
    }
}
