package life.majiang.community.cache;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 热门标签缓存。
 *
 * <p>改造前：JVM 内存里的小顶堆 PriorityQueue，重启丢失、多实例各存各的。
 * <p>改造后：Redis ZSet，{@code ZADD} 写入、{@code ZREVRANGE} 取 TopN，多实例共享同一份数据。
 *
 * <p>为什么用 ZSet 而不是 List：ZSet 天然按 score 排序，取 TopN 不用把全部数据捞出来再排；
 * 而且 score 相同时按 member 字典序兜底，结果稳定。
 *
 * <p>对外接口（{@link #updateTags(Map)} 和 {@link #getHots()}）保持不变，
 * Controller 和定时任务零改动。
 */
@Slf4j
@Component
public class HotTagCache {

    /** 全站共用一个榜单；如果要按周/按月分榜，key 里带上周期即可，如 hot:tag:202611 */
    private static final String HOT_TAG_KEY = "hot:tag";

    /** 写入用的临时榜，写完用 RENAME 原子切换到正式 key */
    private static final String HOT_TAG_TMP_KEY = "hot:tag:tmp";

    private static final int TOP_N = 10;

    @Autowired
    private StringRedisTemplate redisTemplate;

    /**
     * 本地快照：Redis 不可用时兜底，保证首页不会因为缓存故障直接 500。
     * 定时任务线程写、请求线程读，所以用 volatile。
     */
    private volatile List<String> fallback = Collections.emptyList();

    /**
     * 全量刷新榜单：先写到临时 key，再用 RENAME 原子切换。
     *
     * <p>为什么要先删：如果某个标签上一轮在榜、这一轮掉出去了，只 ZADD 是删不掉它的，
     * 它会带着旧分数一直留在 ZSet 里。全量刷新就必须先清空。
     *
     * <p>为什么用临时 key：如果直接在正式 key 上先 DEL 再写，中间会有毫秒级的"空榜"窗口，
     * 这个瞬间进来的请求会看到空列表。改成写临时 key + {@code RENAME} 之后，
     * RENAME 是单条命令，原子执行——读方要么看到旧榜、要么看到新榜，不会看到中间态。
     *
     * <p>附带好处：RENAME 之前旧榜一直完好，万一新榜算错了，至少还能看到上一次的结果。
     */
    public void updateTags(Map<String, Integer> tags) {
        if (tags == null || tags.isEmpty()) {
            return;
        }
        try {
            redisTemplate.delete(HOT_TAG_TMP_KEY);
            tags.forEach((name, score) ->
                    redisTemplate.opsForZSet().add(HOT_TAG_TMP_KEY, name, score.doubleValue()));
            redisTemplate.rename(HOT_TAG_TMP_KEY, HOT_TAG_KEY);

            fallback = topN();
            log.info("HOT_TAG_UPDATED total={} top={}", tags.size(), fallback);
        } catch (Exception e) {
            log.error("hot tag update failed, keep local snapshot", e);
        }
    }

    /**
     * 取 TopN，按分数从高到低。
     *
     * <p>{@code reverseRange} 就是 {@code ZREVRANGE key 0 9}，Redis 内部按 score 排序，
     * 不需要应用层再排一次。
     */
    public List<String> getHots() {
        try {
            List<String> hots = topN();
            if (!hots.isEmpty()) {
                fallback = hots;
            }
            return hots;
        } catch (Exception e) {
            log.error("hot tag read from redis failed, fallback to local snapshot", e);
            return fallback;
        }
    }

    private List<String> topN() {
        Set<String> range = redisTemplate.opsForZSet().reverseRange(HOT_TAG_KEY, 0, TOP_N - 1);
        return range == null ? new ArrayList<>() : new ArrayList<>(range);
    }
}
