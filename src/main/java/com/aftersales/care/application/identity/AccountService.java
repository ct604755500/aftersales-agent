package com.aftersales.care.application.identity;

import static com.aftersales.care.domain.shared.BusinessRules.check;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.aftersales.care.domain.identity.Actor;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/** 验证工作台账号的密码，限制连续登录失败次数，确定用户所属的企业和岗位。 */
@Service
@RequiredArgsConstructor
public class AccountService {
    private final Environment env;
    private final Map<String, Actor> accounts =
            Map.of(
                    "client",
                    new Actor("client", "华东钣金", "customer"),
                    "other",
                    new Actor("other", "新远制造", "customer"),
                    "service",
                    new Actor("service", "售后服务中心", "staff"),
                    "technical",
                    new Actor("technical", "售后服务中心", "technical"),
                    "commercial",
                    new Actor("commercial", "售后服务中心", "commercial"),
                    "finance",
                    new Actor("finance", "售后服务中心", "finance"),
                    "admin",
                    new Actor("admin", "售后服务中心", "admin"));
    private final Map<String, ArrayDeque<Long>> failures = new HashMap<>();

    /**
     * 核对账号、密码和最近的登录失败次数。远程环境必须先为账号设置密码。
     *
     * @return 由服务端确定的用户名、所属企业和角色
     */
    public synchronized Actor authenticate(String username, String password) {
        Actor a = accounts.get(username);
        check(a != null, "账号或密码错误");
        String pw =
                env.getProperty(
                        "CARE_" + a.name().toUpperCase(Locale.ROOT) + "_PASSWORD",
                        env.acceptsProfiles(org.springframework.core.env.Profiles.of("local"))
                                ? "local-" + a.name()
                                : "");
        ArrayDeque<Long> hits = failures.computeIfAbsent(a.name(), k -> new ArrayDeque<>());
        long now = System.currentTimeMillis();
        hits.removeIf(t -> t < now - 60000);
        check(hits.size() < 6, "登录频繁，请稍后再试");
        hits.add(now);
        check(
                !pw.isBlank()
                        && MessageDigest.isEqual(pw.getBytes(UTF_8), password.getBytes(UTF_8)),
                "账号或密码错误");
        hits.clear();
        return a;
    }
}
