package com.aftersales.care.application.catalog;

import static com.aftersales.care.domain.shared.BusinessRules.check;
import static com.aftersales.care.domain.shared.Identifiers.id;

import com.aftersales.care.agent.harness.AgentRelease;
import com.aftersales.care.agent.prompt.AgentPrompts;
import com.aftersales.care.domain.identity.Actor;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 记录每个助手有哪些版本、谁可以使用这些版本，以及新版本如何保存为草稿。 */
@Service
@RequiredArgsConstructor
public class AgentCatalog implements ApplicationRunner {
    private final ReleaseRepository repository;

    // 同一次内置发布共用版本号。已有会话仍使用原来的版本编号。
    private static final int BUILTIN_REVISION = 3;

    /** 内置助手随应用包发布。空库只安装当前版本，旧库追加新版本，重复启动不改动已保存的内容。 */
    @Transactional(rollbackFor = IOException.class)
    public void run(ApplicationArguments args) throws IOException {
        for (String code : List.of("care", "insights")) {
            Optional<AgentRelease> previous = repository.latest(code);
            if (previous.isPresent() && previous.get().revision() >= BUILTIN_REVISION) continue;
            boolean care = code.equals("care");
            String prompt = AgentPrompts.resource(code + "/prompt.md");
            String skill =
                    AgentPrompts.resource(
                            code + "/skills/" + (care ? "intake" : "portfolio") + "/SKILL.md");
            check(
                    !prompt.isBlank()
                            && prompt.length() <= 3000
                            && !skill.isBlank()
                            && skill.length() <= 3000,
                    "内置提示词和技能不能为空或超过 3000 个字符");
            if (previous.isEmpty()) {
                repository.save(
                        new AgentRelease(
                                id(),
                                code,
                                BUILTIN_REVISION,
                                care ? "智能售后助手" : "售后运营分析",
                                prompt,
                                skill));
            } else {
                repository.save(upgrade(previous.get(), prompt, skill));
            }
        }
    }

    /** 更新指令和技能时沿用原来的模型限制、知识权限与记忆设置，不能让草稿因重启变成已发布。 */
    private AgentRelease upgrade(AgentRelease previous, String prompt, String skill) {
        return new AgentRelease(
                id(),
                previous.code(),
                BUILTIN_REVISION,
                previous.title(),
                prompt,
                skill,
                previous.knowledge(),
                previous.modelPolicy(),
                previous.retainContext(),
                previous.compact(),
                previous.knowledgeTool(),
                previous.draft());
    }

    /** 按登录用户的权限列出可供新会话选择的助手版本。 */
    public List<Map<String, Object>> agents(Actor actor) {
        return repository.visible(actor);
    }

    /** 加载指定版本并再次检查权限。即使客户知道内部助手的编号，也不能直接使用它。 */
    public AgentRelease load(Actor actor, String id) {
        AgentRelease r =
                repository.find(id).orElseThrow(() -> new IllegalArgumentException("未授权的版本"));
        check(actor.staff() || !r.code().equals("insights"), "未授权的版本");
        if (r.draft()) actor.requireAdmin();
        if (!r.knowledge().equals("NONE")) actor.requireStaff();
        return r;
    }

    /** 把管理员填写的指令和技能保存为新草稿。这里不能修改内置助手，草稿也不会立即对外开放。 */
    @Transactional
    public void publish(Actor actor, AgentDefinition d) {
        actor.requireAdmin();
        check(!Set.of("care", "insights").contains(d.code()), "内置 Agent 通过代码评审发布");
        String knowledge = java.util.Objects.toString(d.knowledge(), "NONE");
        check(!d.knowledgeTool() || !knowledge.equals("NONE"), "请先指定知识源");
        String body = "---\nname: guide\ndescription: 当前助手的专用工作步骤\n---\n" + d.skill();
        repository.save(
                new AgentRelease(
                        id(),
                        d.code(),
                        repository.nextRevision(d.code()),
                        d.title(),
                        d.prompt(),
                        body,
                        knowledge,
                        java.util.Objects.toString(d.modelPolicy(), "SELECT"),
                        !Boolean.FALSE.equals(d.retainContext()),
                        !Boolean.FALSE.equals(d.compact()),
                        d.knowledgeTool(),
                        true));
    }
}
