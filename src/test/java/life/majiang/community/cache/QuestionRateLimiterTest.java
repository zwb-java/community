package life.majiang.community.cache;

import org.junit.Test;
import org.springframework.context.ApplicationContext;

import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;

/**
 * 限流器的并发测试。
 *
 * 目的：证明原来的 `get + put` 写法在并发下会丢计数。
 *
 * 原始实现：
 *     Integer limit = userLimiter.get(userId, () -> 0);   // 读
 *     userLimiter.put(userId, limit + 1);                  // 写
 * 两个线程可能同时读到 limit=5，然后都写 6 —— 实际发了 2 次帖，只算了 1 次。
 */
public class QuestionRateLimiterTest {

    /** 同一个用户并发发帖的次数 */
    private static final int CONCURRENT_CALLS = 1000;

    /** 规则是第 3 次起拦截，所以 1000 次里应该有 998 次返回 true */
    private static final int EXPECTED_BLOCKED = CONCURRENT_CALLS - 2;

    @Test
    public void 并发发帖时计数不应该丢失() throws Exception {
        QuestionRateLimiter limiter = new QuestionRateLimiter();
        // 事件发布需要 ApplicationContext，这里用 mock 顶替（本测试不关心事件）
        inject(limiter, "applicationContext", mock(ApplicationContext.class));
        // Cache 是 static 的，先清空，避免受其它用例影响
        clearCache(limiter);

        Long userId = 1L;
        AtomicInteger blocked = new AtomicInteger();
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch finishGate = new CountDownLatch(CONCURRENT_CALLS);
        ExecutorService pool = Executors.newFixedThreadPool(50);

        for (int i = 0; i < CONCURRENT_CALLS; i++) {
            pool.submit(() -> {
                try {
                    startGate.await();          // 让所有线程尽量同时起跑
                    if (limiter.reachLimit(userId)) {
                        blocked.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    finishGate.countDown();
                }
            });
        }

        startGate.countDown();
        finishGate.await(30, TimeUnit.SECONDS);
        pool.shutdownNow();

        System.out.println("=== 结果 ===");
        System.out.println("并发调用次数 : " + CONCURRENT_CALLS);
        System.out.println("实际被拦截   : " + blocked.get());
        System.out.println("期望被拦截   : " + EXPECTED_BLOCKED);
        System.out.println("丢失的计数   : " + (EXPECTED_BLOCKED - blocked.get()));

        assertEquals("并发下计数丢失了，说明 get+put 不是原子操作", EXPECTED_BLOCKED, blocked.get());
    }

    private static void inject(Object target, String fieldName, Object value) throws Exception {
        Field f = QuestionRateLimiter.class.getDeclaredField(fieldName);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static void clearCache(Object target) throws Exception {
        Field f = QuestionRateLimiter.class.getDeclaredField("userLimiter");
        f.setAccessible(true);
        com.google.common.cache.Cache<?, ?> cache = (com.google.common.cache.Cache<?, ?>) f.get(null);
        cache.invalidateAll();
    }
}
