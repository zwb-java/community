package life.majiang.community.schedule;

import life.majiang.community.mapper.QuestionExtMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/**
 * 点赞数定时落库。
 *
 * <p>为什么需要：Redis 存在内存里，重启会丢、内存满了会被淘汰（本机配置是 256mb +
 * allkeys-lru）。数据库是底账，必须定期把 Redis 里的计数写回去。
 *
 * <p>两个细节：
 * <ul>
 *   <li>用 {@code SCAN} 而不是 {@code KEYS} —— KEYS 会一次性遍历所有 key 并阻塞 Redis。</li>
 *   <li>写库用「覆盖」而不是「自增」—— Redis 的值是准的，重复执行结果一样（幂等），
 *       多实例部署时就算两个实例同时跑也不会算错。</li>
 * </ul>
 */
@Slf4j
@Component
public class LikeFlushTask {

    /** 必须和 LikeService 里的 CNT_KEY_PATTERN 前缀一致 */
    private static final String CNT_KEY_PREFIX = "like:cnt:";

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private QuestionExtMapper questionExtMapper;

    /**
     * 间隔可配置：默认 5 分钟；本地测试把 app.like.flush-interval-ms 改成 10000（10 秒）。
     */
    @Scheduled(fixedRateString = "${app.like.flush-interval-ms:300000}")
    public void flush() {
        Set<String> keys = scan(CNT_KEY_PREFIX + "*");
        if (keys.isEmpty()) {
            return;
        }
        int updated = 0;
        for (String key : keys) {
            try {
                Long questionId = Long.parseLong(key.substring(CNT_KEY_PREFIX.length()));
                String value = redisTemplate.opsForValue().get(key);
                if (value == null) {
                    continue;
                }
                questionExtMapper.updateLikeCountById(questionId, Integer.parseInt(value));
                updated++;
            } catch (Exception e) {
                // 单个 key 失败不影响其他 key
                log.error("flush like count failed, key={}", key, e);
            }
        }
        log.info("LIKE_FLUSH_DONE keys={} updated={}", keys.size(), updated);
    }

    private Set<String> scan(String pattern) {
        Set<String> keys = new HashSet<>();
        ScanOptions options = ScanOptions.scanOptions().match(pattern).count(100).build();
        // Spring Data Redis 2.1 里 scan 在 RedisConnection 上，RedisTemplate 上没有这个重载
        RedisConnection connection = redisTemplate.getConnectionFactory().getConnection();
        try {
            Cursor<byte[]> cursor = connection.scan(options);
            while (cursor.hasNext()) {
                keys.add(new String(cursor.next(), StandardCharsets.UTF_8));
            }
        } finally {
            connection.close();
        }
        return keys;
    }
}
