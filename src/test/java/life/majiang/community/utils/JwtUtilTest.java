package life.majiang.community.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/**
 * JWT 工具类的测试。
 *
 * 重点验证三件事：
 *  1. 正常签发能被解出来；
 *  2. 内容被篡改 → 失效（签名校验的作用）；
 *  3. 过期 → 失效。
 */
public class JwtUtilTest {

    private static final String SECRET = "community-jwt-secret-key-please-change-in-production";

    @Test
    public void 签发的token能被解出原userId() {
        JwtUtil util = new JwtUtil(SECRET, 7);

        String token = util.generate(42L);
        System.out.println("token 长度 = " + token.length());
        System.out.println("token = " + token);

        assertNotNull(token);
        assertEquals(Long.valueOf(42L), util.parseUserId(token));
    }

    @Test
    public void 篡改内容后签名失效() {
        JwtUtil util = new JwtUtil(SECRET, 7);
        String token = util.generate(42L);

        // 把 payload 里的一段改掉，但保留原签名 —— 签名对不上就应该被拒绝
        String[] parts = token.split("\\.");
        String tampered = parts[0] + "." + parts[1] + "X." + parts[2];

        assertNull("内容被改过，必须解析失败", util.parseUserId(tampered));
    }

    @Test
    public void 换个密钥签的token不被接受() {
        JwtUtil attacker = new JwtUtil("another-secret-key-at-least-32-bytes-long-xxxxx", 7);
        JwtUtil server = new JwtUtil(SECRET, 7);

        String forged = attacker.generate(1L);   // 冒充 userId=1

        assertNull("不是同一密钥签的，必须拒绝", server.parseUserId(forged));
    }

    @Test
    public void 过期token失效() {
        JwtUtil expired = new JwtUtil(SECRET, -1);   // 过期时间设成过去
        String token = expired.generate(42L);

        assertNull("已过期，必须解析失败", expired.parseUserId(token));
    }

    @Test
    public void 空token返回null() {
        JwtUtil util = new JwtUtil(SECRET, 7);
        assertNull(util.parseUserId(null));
        assertNull(util.parseUserId(""));
        assertNull(util.parseUserId("不是token"));
    }
}
