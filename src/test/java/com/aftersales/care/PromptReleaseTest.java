package com.aftersales.care;

import static org.junit.jupiter.api.Assertions.*;

import com.aftersales.care.agent.harness.AgentEngine;
import com.aftersales.care.agent.harness.AgentRelease;
import com.aftersales.care.agent.prompt.AgentPrompts;
import com.aftersales.care.agent.subagent.EvidenceReviewer;
import com.aftersales.care.application.catalog.AgentCatalog;
import com.aftersales.care.application.catalog.ReleaseRepository;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.domain.shared.Identifiers;
import io.agentscope.core.message.*;
import io.agentscope.core.model.*;
import io.agentscope.harness.agent.skill.runtime.SkillLoadTool;
import io.agentscope.harness.agent.subagent.SubagentDeclaration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;

/** 用内存库和本地模型检查提示词升级与运行时装配，不请求真实供应商。 */
@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:care;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "care.job-delay=360000",
            "care.master-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
        })
@Transactional
class PromptReleaseTest {
    @Autowired AgentCatalog catalog;
    @Autowired ReleaseRepository releases;
    @Autowired AgentEngine engine;
    @Autowired JdbcTemplate db;

    /** 模拟已有 v1 的环境。升级后旧版本仍可读取，原有模型限制不变，再次启动不重复发布。 */
    @Test
    void upgradeOnceWithoutChangingHistory() throws Exception {
        String id = releases.latest("care").orElseThrow().id();
        db.update(
                "update agent_release set revision=1,prompt='旧版指令',skill='旧版技能',model_policy='SYSTEM',compact=false where id=?",
                id);
        AgentRelease old = releases.find(id).orElseThrow();
        catalog.run(null);
        AgentRelease current = releases.latest("care").orElseThrow();
        assertEquals(3, current.revision());
        assertNotEquals(old.id(), current.id());
        assertEquals(old, releases.find(id).orElseThrow());
        assertEquals("SYSTEM", current.modelPolicy());
        assertFalse(current.compact());
        assertEquals(AgentPrompts.resource("care/prompt.md"), current.prompt());
        assertEquals(AgentPrompts.resource("care/skills/intake/SKILL.md"), current.skill());
        catalog.run(null);
        assertEquals(current, releases.latest("care").orElseThrow());
        assertEquals(
                2,
                db.queryForObject(
                        "select count(*) from agent_release where code='care'", Integer.class));
        assertEquals(
                1,
                db.queryForObject(
                        "select count(*) from agent_release where code='insights'", Integer.class));
    }

    /** 读取 SDK 中实际注册的复核指令，检查新旧版本分开、复核不增加工具权限。 */
    @Test
    void reviewerUsesMatchingInstructions() throws Exception {
        SubagentDeclaration reviewer = EvidenceReviewer.definition(2);
        assertEquals(AgentPrompts.resource("care/reviewer.md"), reviewer.getInlineAgentsBody());
        assertTrue(reviewer.getInlineAgentsBody().contains("不宜承诺"));
        assertNotEquals(
                reviewer.getInlineAgentsBody(),
                EvidenceReviewer.definition(1).getInlineAgentsBody());
        assertTrue(reviewer.getTools().isEmpty());
        assertEquals(2, reviewer.getMaxIters());
    }

    /** 让本地替身按流式协议请求技能，核对系统消息和 SDK 实际返回的技能正文。 */
    @Test
    void modelReceivesCorrectPromptAndSkill() throws Exception {
        Actor actor = new Actor("service", "售后服务中心", "staff");
        for (String code : List.of("care", "insights")) {
            AgentRelease agent = releases.latest(code).orElseThrow();
            String skill = code.equals("care") ? "intake" : "portfolio";
            String prompt = AgentPrompts.resource(code + "/prompt.md");
            assertEquals(3, agent.revision());
            assertEquals(prompt, agent.prompt());
            assertEquals(
                    AgentPrompts.resource(code + "/skills/" + skill + "/SKILL.md"), agent.skill());
            AtomicReference<String> message = new AtomicReference<>();
            AtomicBoolean loaded = new AtomicBoolean();
            Model capture =
                    new Model() {
                        public String getModelName() {
                            return "prompt-capture";
                        }

                        public Flux<ChatResponse> stream(
                                List<Msg> msgs, List<ToolSchema> tools, GenerateOptions options) {
                            if (message.get() != null) {
                                String expected = code.equals("care") ? "## 先确定对象" : "## 选择统计窗口";
                                loaded.set(
                                        msgs.stream()
                                                .flatMap(
                                                        m ->
                                                                m
                                                                        .getContentBlocks(
                                                                                ToolResultBlock
                                                                                        .class)
                                                                        .stream())
                                                .flatMap(result -> result.getOutput().stream())
                                                .filter(TextBlock.class::isInstance)
                                                .map(TextBlock.class::cast)
                                                .anyMatch(
                                                        block ->
                                                                block.getText()
                                                                        .contains(expected)));
                                return Flux.just(
                                        new ChatResponse(
                                                "finish",
                                                List.of(TextBlock.builder().text("已读").build()),
                                                new ChatUsage(1, 1, 0.1),
                                                Map.of(),
                                                "stop"));
                            }
                            message.set(
                                    msgs.stream()
                                            .filter(m -> m.getRole() == MsgRole.SYSTEM)
                                            .map(Msg::getTextContent)
                                            .collect(java.util.stream.Collectors.joining("\n")));
                            return Flux.just(
                                    new ChatResponse(
                                            "capture",
                                            List.of(
                                                    new ToolUseBlock(
                                                            "load",
                                                            SkillLoadTool.TOOL_NAME,
                                                            Map.of(
                                                                    "skillId",
                                                                    skill + "_release",
                                                                    "path",
                                                                    "SKILL.md"),
                                                            "{\"skillId\":\""
                                                                    + skill
                                                                    + "_release\",\"path\":\"SKILL.md\"}",
                                                            Map.of())),
                                            new ChatUsage(1, 1, 0.1),
                                            Map.of(),
                                            "tool_calls"));
                        }
                    };
            engine.answer(agent, actor, Identifiers.id(), capture, "测试资料", "测试问题", s -> {});
            assertNotNull(message.get());
            assertTrue(loaded.get(), code + " 必须读取对应版本的技能正文");
            assertTrue(message.get().contains(prompt.strip()), code);
            assertTrue(message.get().contains("使用本 Agent 的 " + skill + " 技能"), code);
            assertFalse(message.get().contains("测试问题"));
        }
    }
}
