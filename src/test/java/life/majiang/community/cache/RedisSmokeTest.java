package life.majiang.community.cache;

import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.junit4.SpringRunner;

/**
 * Redis 连通性冒烟测试。
 *
 * <p>这三个用例覆盖了点赞功能要用的全部 Redis 操作：
 * <ul>
 *   <li>set / get —— 普通读写</li>
 *   <li>sadd 两次 —— 集合去重，第二次返回 0</li>
 *   <li>increment / decrement —— 计数自增自减</li>
 * </ul>
 *
 * <p>注意：Spring Boot 的 Redis 连接是懒加载的，应用启动成功不代表能连上。
 * 只有这里跑通，才算真正接通。
 */
@RunWith(SpringRunner.class)
@SpringBootTest
public class RedisSmokeTest {

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Test
    public void setThenGet() {
        redisTemplate.opsForValue().set("smoke:key", "hello");
        String value = redisTemplate.opsForValue().get("smoke:key");
        Assert.assertEquals("hello", value);
        redisTemplate.delete("smoke:key");
    }

    @Test
    public void addToSetTwice() {
        String key = "smoke:like:1";
        redisTemplate.delete(key);

        Long first = redisTemplate.opsForSet().add(key, "100");
        Long second = redisTemplate.opsForSet().add(key, "100");

        // 第一次加进去返回 1，第二次重复添加返回 0 —— 点赞防重复就靠这个
        Assert.assertEquals(Long.valueOf(1L), first);
        Assert.assertEquals(Long.valueOf(0L), second);
        Assert.assertEquals(Long.valueOf(1L), redisTemplate.opsForSet().size(key));

        redisTemplate.delete(key);
    }

    @Test
    public void incrAndDecr() {
        String key = "smoke:cnt";
        redisTemplate.delete(key);

        redisTemplate.opsForValue().increment(key);
        redisTemplate.opsForValue().increment(key);
        Assert.assertEquals("2", redisTemplate.opsForValue().get(key));

        redisTemplate.opsForValue().decrement(key);
        Assert.assertEquals("1", redisTemplate.opsForValue().get(key));

        redisTemplate.delete(key);
    }
}
