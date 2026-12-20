package com.aftersales.care.agent.harness;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.agent.permission.AgentPermissions;
import com.aftersales.care.agent.prompt.AgentPrompts;
import com.aftersales.care.agent.skill.SkillBundle;
import com.aftersales.care.agent.subagent.EvidenceReviewer;
import com.aftersales.care.agent.tool.PortfolioTool;
import com.aftersales.care.agent.tool.ServiceSnapshotTool;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.infrastructure.storage.RunWorkspace;
import com.aftersales.care.memory.compaction.CompactionPolicy;
import com.aftersales.care.observability.tracing.AgentSpan;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.AgentResultEvent;
import io.agentscope.core.event.ModelCallStartEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.model.ExecutionConfig;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.harness.agent.HarnessAgent;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

/** 每次提问都创建一个独立的助手和临时目录。助手可以查资料，提交申请仍需用户在页面上确认。 */
@Service
public class AgentEngine {
    private final HarnessStorage storage;
    private final Path parent;
    private final Environment env;

    /** 为助手设定临时目录，由部署环境决定使用独立内存还是远程存储。 */
    public AgentEngine(
            Environment env,
            HarnessStorage storage,
            @Value("${app.memory.workspace:${java.io.tmpdir}/care-workspaces}") String parent) {
        this.env = env;
        this.storage = storage;
        this.parent = Path.of(parent).resolve("care");
    }

    /**
     * 用用户选定的助手版本回答一次提问。 根据版本加载技能和只读工具，最多运行六轮。无论回答成功还是失败，结束时都要关闭助手并清理临时文件。
     *
     * @param release 本次使用的助手版本，决定可以读取的资料和使用的工具
     * @param actor 当前登录用户
     * @param run 本次提问的编号，用来隔离不同请求的推理记录
     * @param model 已选好密钥、能记录用量的模型
     * @param facts 只读工具可以返回给模型的资料，已按用户权限筛选
     * @param prompt 发给模型的内容，包括历史对话、参考资料和这次的问题
     * @param listener 每当助手使用业务工具时，用它记录工具名称
     * @return 模型最后给出的非空答复
     * @throws IOException 无法准备技能文件、读取复核说明或清理临时目录
     */
    public String answer(
            AgentRelease release,
            Actor actor,
            String run,
            Model model,
            String facts,
            String prompt,
            Consumer<String> listener)
            throws IOException {
        return answer(release, actor, run, model, facts, prompt, listener, null);
    }

    /** 只推送主助手的正文增量。新一轮推理先清空预览，子助手、思考及工具输入输出不发给页面。缺少唯一终态或流中途失败时整轮失败。 */
    static Msg streamReply(Flux<AgentEvent> events, Consumer<String> preview) {
        return events.filter(event -> event.getSource() == null)
                .doOnNext(
                        event -> {
                            if (event instanceof ModelCallStartEvent) preview.accept("");
                            if (event instanceof TextBlockDeltaEvent text
                                    && text.getDelta() != null
                                    && !text.getDelta().isEmpty()) preview.accept(text.getDelta());
                        })
                .ofType(AgentResultEvent.class)
                .map(AgentResultEvent::getResult)
                .single()
                .block(Duration.ofSeconds(110));
    }

    /** 共用同一套版本、工具和运行上下文。传入预览回调时订阅一次事件流，未传入时直接等待完整回答。 */
    public String answer(
            AgentRelease release,
            Actor actor,
            String run,
            Model model,
            String facts,
            String prompt,
            Consumer<String> listener,
            Consumer<String> preview)
            throws IOException {
        try (RunWorkspace work = RunWorkspace.create(parent)) {
            SkillBundle bundle = SkillBundle.install(work.path(), release);
            boolean care = "care".equals(release.code()),
                    report = "insights".equals(release.code());
            Toolkit toolkit = new Toolkit();
            if (care) toolkit.registerTool(new ServiceSnapshotTool(facts, listener));
            if (release.knowledgeTool())
                toolkit.registerTool(
                        new com.aftersales.care.agent.tool.KnowledgeTool(facts, listener));
            if (report) toolkit.registerTool(new PortfolioTool(facts, listener));
            HarnessAgent.Builder builder =
                    HarnessAgent.builder()
                            .name(release.code())
                            .agentId(release.id())
                            .model(model)
                            .sysPrompt(AgentPrompts.system(release, bundle.name()))
                            .workspace(work.path())
                            .skillRepository(bundle.repository())
                            .toolkit(toolkit)
                            .maxIters(6)
                            .disableDynamicSkills()
                            .disableDynamicSubagents()
                            .disableDefaultWorkspaceSkills()
                            .disableWorkspaceContext()
                            .disableMemoryHooks()
                            .disableMemoryTools()
                            .disableTranscript()
                            .disableShellTool()
                            .disableWebTools()
                            .disableFilesystemTools()
                            .disableAtPathExpansion()
                            .disableToolResultEviction()
                            .enableAgentTracingLog(false)
                            .generateOptions(
                                    GenerateOptions.builder()
                                            .maxTokens(
                                                    env.getProperty(
                                                            "app.agent.max-tokens",
                                                            Integer.class,
                                                            4096))
                                            .temperature(
                                                    env.getProperty(
                                                            "app.agent.temperature",
                                                            Double.class,
                                                            0.1))
                                            .build())
                            .modelExecutionConfig(
                                    ExecutionConfig.builder()
                                            .timeout(
                                                    DurationStyle.detectAndParse(
                                                            env.getProperty(
                                                                    "app.agent.timeout", "35s")))
                                            .maxAttempts(1)
                                            .build());
            if (release.compact()
                    && env.getProperty("care.compaction.enabled", Boolean.class, true))
                builder.compaction(CompactionPolicy.standard());
            else builder.disableCompaction();
            AgentPermissions.configure(builder, toolkit, care);
            if (care) builder.subagent(EvidenceReviewer.definition(release.revision()));
            else builder.disableSubagents();
            storage.configure(builder);
            try (AgentSpan span = new AgentSpan("care.harness", run);
                    HarnessAgent agent = builder.build()) {
                RuntimeContext context =
                        RuntimeContext.builder().userId(actor.name()).sessionId(run).build();
                Msg reply =
                        preview == null
                                ? agent.call(new UserMessage(prompt), context)
                                        .block(Duration.ofSeconds(110))
                                : streamReply(
                                        agent.streamEvents(new UserMessage(prompt), context),
                                        preview);
                check(
                        reply != null
                                && reply.getTextContent() != null
                                && !reply.getTextContent().isBlank(),
                        "模型没有返回可用内容");
                return reply.getTextContent();
            }
        }
    }
}
