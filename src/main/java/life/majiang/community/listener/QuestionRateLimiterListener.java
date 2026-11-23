package life.majiang.community.listener;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import life.majiang.community.listener.event.QuestionRateLimiterEvent;
import life.majiang.community.mapper.QuestionMapper;
import life.majiang.community.mapper.UserMapper;
import life.majiang.community.model.Question;
import life.majiang.community.model.QuestionExample;
import life.majiang.community.model.User;
import org.springframework.scheduling.annotation.Async;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
public class QuestionRateLimiterListener implements ApplicationListener<QuestionRateLimiterEvent> {

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private QuestionMapper questionMapper;

    private static Cache<Long, Integer> disableUsers = CacheBuilder.newBuilder()
            // 原值是 10：超过 10 个用户就会被淘汰，计数直接归零。
            // 而触发禁用要累计 60 次，多人违规时谁也攒不到 —— 风控形同虚设。
            .maximumSize(10000)
            .expireAfterWrite(1, TimeUnit.HOURS)
            .build();

    @Async
    @Override
    public void onApplicationEvent(QuestionRateLimiterEvent event) {
        // 同样用原子累加，避免并发丢计数
        int count = disableUsers.asMap().merge(event.getUserId(), 1, Integer::sum);
        log.info("receive rate limit event : {}, count : {}", event.getUserId(), count);
        // merge 返回累加后的值，所以第 61 次事件时 count == 61
        if (count > 60) {
            User user = userMapper.selectByPrimaryKey(event.getUserId());
            if (user != null) {
                user.setDisable(1);
                log.info("disable user {}", event.getUserId());
                userMapper.updateByPrimaryKey(user);
            }
            QuestionExample example = new QuestionExample();
            example.createCriteria().andCreatorEqualTo(event.getUserId());
            List<Question> questions = questionMapper.selectByExample(example);
            if (questions != null && questions.size() != 0) {
                for (Question question : questions) {
                    log.info("disable user {} and delete posts {}", event.getUserId(), question.getId());
                    questionMapper.deleteByPrimaryKey(question.getId());
                }
            }
        }
    }
}
