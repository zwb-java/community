package life.majiang.community.service;

import life.majiang.community.mapper.QuestionExtMapper;
import life.majiang.community.mapper.QuestionMapper;
import life.majiang.community.model.Question;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 帖子点赞。
 *
 * <p>设计取舍：
 * <ul>
 *   <li>去重交给 Redis Set —— {@code SADD} 是原子操作，返回 1 表示新赞、0 表示已赞过，
 *       不需要「先查再写」两步（那正是限流计数丢失的根因）。</li>
 *   <li>计数用 Redis String 的 {@code INCR/DECR} —— 原子自增，也不用查库。</li>
 *   <li>数据库只承担两件事：定时落库（底账）、Redis 不可用时降级。</li>
 * </ul>
 *
 * <p>key 约定：
 * <pre>
 *   like:q:{qid}     Set     点赞用户集合，用于去重
 *   like:cnt:{qid}   String  点赞总数
 * </pre>
 */
@Slf4j
@Service
public class LikeService {

    private static final String SET_KEY_PATTERN = "like:q:%d";
    private static final String CNT_KEY_PATTERN = "like:cnt:%d";

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private QuestionMapper questionMapper;

    @Autowired
    private QuestionExtMapper questionExtMapper;

    /**
     * 点赞。重复点赞不会增加计数。
     *
     * @return 点赞后的总数
     */
    public long like(Long questionId, Long userId) {
        String setKey = setKey(questionId);
        String cntKey = cntKey(questionId);
        try {
            Long added = redisTemplate.opsForSet().add(setKey, String.valueOf(userId));
            // 只有真的新加进去（返回 1）才动计数，否则会重复累加
            if (added != null && added == 1L) {
                ensureCountInitialized(questionId, cntKey);
                redisTemplate.opsForValue().increment(cntKey);
            }
            return readCount(cntKey);
        } catch (Exception e) {
            log.error("like redis failed, fallback to db. qid={}, uid={}", questionId, userId, e);
            return incrInDb(questionId, 1);
        }
    }

    /**
     * 取消点赞。没赞过时不会减少计数。
     *
     * @return 取消后的总数
     */
    public long unlike(Long questionId, Long userId) {
        String setKey = setKey(questionId);
        String cntKey = cntKey(questionId);
        try {
            Long removed = redisTemplate.opsForSet().remove(setKey, String.valueOf(userId));
            if (removed != null && removed == 1L) {
                Long value = redisTemplate.opsForValue().decrement(cntKey);
                // 防御：计数不该为负（可能 Redis 里的计数被清过）
                if (value != null && value < 0) {
                    redisTemplate.opsForValue().set(cntKey, "0");
                    return 0L;
                }
                return value == null ? 0L : value;
            }
            return readCount(cntKey);
        } catch (Exception e) {
            log.error("unlike redis failed, fallback to db. qid={}, uid={}", questionId, userId, e);
            return incrInDb(questionId, -1);
        }
    }

    /**
     * 查询点赞数。缓存未命中时回源数据库并回填。
     */
    public long count(Long questionId) {
        String cntKey = cntKey(questionId);
        try {
            String cached = redisTemplate.opsForValue().get(cntKey);
            if (cached != null) {
                return Long.parseLong(cached);
            }
            long dbCount = countInDb(questionId);
            ensureCountInitialized(questionId, cntKey);
            return dbCount;
        } catch (Exception e) {
            log.error("count redis failed, fallback to db. qid={}", questionId, e);
            return countInDb(questionId);
        }
    }

    /**
     * 当前用户是否已点赞。
     */
    public boolean hasLiked(Long questionId, Long userId) {
        if (userId == null) {
            return false;
        }
        try {
            Boolean member = redisTemplate.opsForSet().isMember(setKey(questionId), String.valueOf(userId));
            return Boolean.TRUE.equals(member);
        } catch (Exception e) {
            log.error("hasLiked redis failed. qid={}, uid={}", questionId, userId, e);
            // 降级时无法判断是否赞过，按「未赞过」处理，让用户可以点
            return false;
        }
    }

    // ---------------- 内部方法 ----------------

    private String setKey(Long questionId) {
        return String.format(SET_KEY_PATTERN, questionId);
    }

    private String cntKey(Long questionId) {
        return String.format(CNT_KEY_PATTERN, questionId);
    }

    /**
     * 计数 key 不存在时用数据库的值初始化。
     * 用 setIfAbsent 而不是 hasKey + set，避免并发下重复初始化把计数覆盖回去。
     */
    private void ensureCountInitialized(Long questionId, String cntKey) {
        Boolean exists = redisTemplate.hasKey(cntKey);
        if (Boolean.TRUE.equals(exists)) {
            return;
        }
        redisTemplate.opsForValue().setIfAbsent(cntKey, String.valueOf(countInDb(questionId)));
    }

    private long readCount(String cntKey) {
        String cached = redisTemplate.opsForValue().get(cntKey);
        if (cached == null) {
            return 0L;
        }
        try {
            return Long.parseLong(cached);
        } catch (NumberFormatException e) {
            log.warn("redis 计数不是数字，按 0 处理. key={}, value={}", cntKey, cached);
            return 0L;
        }
    }

    private long countInDb(Long questionId) {
        Question question = questionMapper.selectByPrimaryKey(questionId);
        if (question == null || question.getLikeCount() == null) {
            return 0L;
        }
        return question.getLikeCount();
    }

    /**
     * 降级路径：直接改数据库。delta 为 +1 或 -1。
     */
    private long incrInDb(Long questionId, int delta) {
        Question update = new Question();
        update.setId(questionId);
        update.setLikeCount(delta);
        questionExtMapper.incLikeCount(update);
        long now = countInDb(questionId);
        return Math.max(now, 0L);
    }
}
