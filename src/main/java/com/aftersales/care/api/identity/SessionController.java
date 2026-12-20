package com.aftersales.care.api.identity;

import com.aftersales.care.application.identity.AccountService;
import com.aftersales.care.domain.identity.Actor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 负责登录、查询当前用户和退出登录，后续业务接口从会话中取得身份。 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class SessionController {
    private final AccountService accounts;

    /** 用户登录时提交的账号和密码。日志中不能记录密码。 */
    record Credentials(@NotBlank String username, @Size(max = 120) @NotBlank String password) {}

    /** 登录成功后换用新会话保存用户身份，旧会话随即失效。 */
    @PostMapping("/login")
    public Actor login(@RequestBody @Valid Credentials body, HttpServletRequest req) {
        Actor a = accounts.authenticate(body.username(), body.password());
        if (req.getSession(false) != null) req.getSession().invalidate();
        req.getSession().setAttribute("actor", a);
        return a;
    }

    /** 返回当前登录用户及角色，供页面刷新后恢复相应的菜单。 */
    @GetMapping("/me")
    public Actor me(@SessionAttribute Actor actor) {
        return actor;
    }

    /** 退出登录并使本次会话失效。再次访问业务数据前需要重新登录。 */
    @PostMapping("/logout")
    public void logout(HttpSession s) {
        s.invalidate();
    }
}
