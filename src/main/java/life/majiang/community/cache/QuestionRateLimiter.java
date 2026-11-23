package life.majiang.community.cache;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.collect.Lists;
import life.majiang.community.dto.QuestionDTO;
import life.majiang.community.listener.event.QuestionRateLimiterEvent;
import life.majiang.community.mapper.QuestionExtMapper;
import life.majiang.community.mapper.UserMapper;
import life.majiang.community.model.Question;
import life.majiang.community.model.User;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j
public class QuestionRateLimiter {

    @Autowired
    private ApplicationContext applicationContext;

    private static Cache<Long, Integer> userLimiter = CacheBuilder.newBuilder()
            .maximumSize(1000)
            .expireAfterWrite(1, TimeUnit.MINUTES)
            .removalListener(entity -> log.info("QUESTIONS_RATE_LIMITER_REMOVE:{}", entity.getKey()))
            .build();

    public boolean reachLimit(Long userId) {
        // asMap().merge 是 ConcurrentMap 的原子操作：key 不存在就放 1，存在就累加。
        // 原来的 get + put 分两步，并发下两个线程会读到同一个旧值，导致丢计数
        // （实测 1000 次并发调用丢了 50 次，见 QuestionRateLimiterTest）。
        int count = userLimiter.asMap().merge(userId, 1, Integer::sum);
        log.info("user : {} post count : {}", userId, count);
        // merge 返回的是累加「之后」的值，所以第 3 次发帖时 count == 3
        boolean isReachLimited = count > 2;
        if (isReachLimited) {
            applicationContext.publishEvent(new QuestionRateLimiterEvent(this, userId));
        }
        return isReachLimited;
    }
}
