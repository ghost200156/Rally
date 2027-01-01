package cn.rally.component.cache;

import cn.rally.repository.FeedRepository;
import cn.rally.vo.FeedView;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Component;

@Component
@Profile("cluster")
public class FeedCache {
    private final StringRedisTemplate redis;
    private final FeedRepository community;

    public FeedCache(StringRedisTemplate redis, FeedRepository community) {
        this.redis=redis;
        this.community=community;
    }

    public void changed(long user,String kind) {
        if(kind.equals("follow")) redis.delete("rally:feed:"+user);
        if(kind.equals("punch")) {
            var today=LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
            String key="rally:punch:"+YearMonth.from(today);
            redis.opsForValue().setBit(key+":"+today.getDayOfMonth(),user,true);
            redis.expire(key+":"+today.getDayOfMonth(),Duration.ofDays(35));
        }
    }

    // Only cache IDs. Likes and follow state are always read from SQL.
    public List<FeedView> firstPage(long user) {
        String key="rally:feed:"+user;
        var ids=redis.opsForZSet().reverseRange(key,0,9);
        if(ids==null || ids.isEmpty()) {
            var rows=community.feed(user,Long.MAX_VALUE,true);
            Set<ZSetOperations.TypedTuple<String>> page=new HashSet<>();
            for(var row:rows) page.add(ZSetOperations.TypedTuple.of(Long.toString(row.id()),(double)row.id()));
            if(!page.isEmpty()) {
                redis.opsForZSet().add(key,page);
                redis.expire(key,Duration.ofSeconds(30));
            }
            return rows;
        }
        return community.pageByIds(user,ids);
    }

    public void invalidate(long note) {
        long cursor=0;
        while(true) {
            var batch=community.followers(note,cursor);
            if(batch.isEmpty()) return;
            redis.delete(batch.stream().map(i->"rally:feed:"+i).toList());
            cursor=batch.get(batch.size()-1);
        }
    }
}
