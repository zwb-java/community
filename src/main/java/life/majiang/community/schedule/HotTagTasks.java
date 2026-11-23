package life.majiang.community.schedule;

import life.majiang.community.cache.HotTagCache;
import life.majiang.community.mapper.QuestionExtMapper;
import life.majiang.community.model.Question;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Created by codedrinker on 2019/8/1.
 */
@Component
@Slf4j
public class HotTagTasks {

    @Autowired
    private QuestionExtMapper questionExtMapper;

    @Autowired
    private HotTagCache hotTagCache;

    @Scheduled(fixedRate = 1000 * 60 * 60 * 3)    // 原来：3 小时
    //@Scheduled(fixedRate = 10000)                  // 临时：10 秒

    public void hotTagSchedule() {
        int limit = 20;
        long lastId = 0L;
        log.info("hotTagSchedule start {}", new Date());

        Map<String, Integer> priorities = new HashMap<>();
        List<Question> list;

        do {
            list = questionExtMapper.selectByCursor(lastId, limit); 
            for (Question question : list) {
                String[] tags = StringUtils.split(question.getTag(), ",");
                for (String tag : tags) {
                    Integer priority = priorities.get(tag);
                    if (priority != null) {
                        priorities.put(tag, priority + 5 + question.getCommentCount());
                    } else {
                        priorities.put(tag, 5 + question.getCommentCount());
                    }
                }
            }
            if (!list.isEmpty()) {
                lastId = list.get(list.size() - 1).getId();
            }
        } while (list.size() == limit);

        hotTagCache.updateTags(priorities);
        log.info("hotTagSchedule stop {}", new Date());
    }

}
