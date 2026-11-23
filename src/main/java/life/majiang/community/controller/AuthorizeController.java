package life.majiang.community.controller;

import life.majiang.community.model.User;
import life.majiang.community.provider.GithubProvider;
import life.majiang.community.service.UserService;
import life.majiang.community.strategy.LoginUserInfo;
import life.majiang.community.strategy.UserStrategy;
import life.majiang.community.strategy.UserStrategyFactory;
import life.majiang.community.utils.JwtUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * Created by codedrinker on 2019/4/24.
 */
@Controller
@Slf4j
public class AuthorizeController {

    @Autowired
    private UserStrategyFactory userStrategyFactory;

    @Autowired
    private GithubProvider githubProvider;

    @Value("${github.client.id}")
    private String clientId;

    @Value("${github.client.secret}")
    private String clientSecret;

    @Value("${github.redirect.uri}")
    private String redirectUri;

    @Autowired
    private UserService userService;

    @Autowired
    private JwtUtil jwtUtil;

    /** Cookie 名沿用 token，旧客户端无需改动；只是值从 UUID 换成了 JWT */
    private static final String COOKIE_NAME = "token";

    /** Cookie 有效期 7 天，和 application.properties 里的 app.jwt.expire-days 保持一致 */
    private static final int COOKIE_MAX_AGE = 7 * 24 * 60 * 60;

    @GetMapping("/callback/{type}")
    public String newCallback(@PathVariable(name = "type") String type,
                              @RequestParam(name = "code") String code,
                              @RequestParam(name = "state", required = false) String state,
                              HttpServletRequest request,
                              HttpServletResponse response) {
        UserStrategy userStrategy = userStrategyFactory.getStrategy(type);
        LoginUserInfo loginUserInfo = userStrategy.getUser(code, state);
        if (loginUserInfo != null && loginUserInfo.getId() != null) {
            User user = new User();
            user.setName(loginUserInfo.getName());
            user.setAccountId(String.valueOf(loginUserInfo.getId()));
            user.setType(type);
            user.setAvatarUrl(loginUserInfo.getAvatarUrl());
            userService.createOrUpdate(user);

            // 签发 JWT：payload 里带 userId，服务端验签即可确认身份，不需要把 token 存库
            // （原来的 user.token 列只有 varchar(36)，JWT 有 200 多字符，根本存不下 ——
            //   这本身就说明：JWT 的设计前提是「不存储」）
            User dbUser = userService.findByAccountIdAndType(user.getAccountId(), type);
            if (dbUser == null) {
                log.error("登录通过但查不到用户，accountId={}，type={}", user.getAccountId(), type);
                return "redirect:/";
            }
            String jwt = jwtUtil.generate(dbUser.getId());

            Cookie cookie = new Cookie(COOKIE_NAME, jwt);
            cookie.setMaxAge(COOKIE_MAX_AGE);
            cookie.setHttpOnly(true);   // 前端 JS 读不到，降低 XSS 窃取风险
            cookie.setPath("/");
            response.addCookie(cookie);
            return "redirect:/";
        } else {
            log.error("callback get github error,{}", loginUserInfo);
            // 登录失败，重新登录
            return "redirect:/";
        }
    }

    @GetMapping("/logout")
    public String logout(HttpServletRequest request,
                         HttpServletResponse response) {
        request.getSession().invalidate();
        Cookie cookie = new Cookie(COOKIE_NAME, null);
        cookie.setMaxAge(0);
        cookie.setPath("/");
        response.addCookie(cookie);
        return "redirect:/";
    }
}
