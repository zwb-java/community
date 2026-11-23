package life.majiang.community.utils;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 的签发与校验。
 *
 * 和原来「UUID 存库」的区别：
 *  - 原方案 token 本身没有含义，必须查 user 表比对才知道是谁 —— 每次请求一次 DB 查询；
 *  - JWT 把 userId 写进 payload 并签名，服务端验签即可信任，不需要存库。
 *
 * 代价：签发出去就没法主动作废。用户改密码、管理员踢下线，旧 token 在过期前依然有效。
 * 要解决只能加「黑名单」（存 Redis，按 jti 或签发时间判断），这就又有状态了。
 * 所以 JWT 不是「Session 的升级版」，是另一种取舍。
 */
@Slf4j
@Component
public class JwtUtil {

    /** HS256 要求密钥至少 256 位（32 字节），否则 jjwt 会抛 WeakKeyException */
    private final SecretKey key;

    private final long expireMillis;

    public JwtUtil(@Value("${app.jwt.secret}") String secret,
                   @Value("${app.jwt.expire-days:7}") int expireDays) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expireMillis = expireDays * 24L * 60 * 60 * 1000;
    }

    /** 签发：sub 放 userId，附带签发时间和过期时间 */
    public String generate(Long userId) {
        Date now = new Date();
        return Jwts.builder()
                .setSubject(String.valueOf(userId))
                .setIssuedAt(now)
                .setExpiration(new Date(now.getTime() + expireMillis))
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    /**
     * 校验并取出 userId。
     * 签名不对、格式错、已过期，一律返回 null —— 调用方只需要判断「有没有登录」。
     */
    public Long parseUserId(String token) {
        if (token == null || token.trim().isEmpty()) {
            return null;
        }
        try {
            Claims claims = Jwts.parserBuilder()
                    .setSigningKey(key)
                    .build()
                    .parseClaimsJws(token)
                    .getBody();
            return Long.valueOf(claims.getSubject());
        } catch (ExpiredJwtException e) {
            log.warn("JWT 已过期：{}", e.getMessage());
        } catch (JwtException | IllegalArgumentException e) {
            log.warn("JWT 非法：{}", e.getMessage());
        }
        return null;
    }
}
