package com.lanhao.care.agent.harness;

import static com.lanhao.care.domain.shared.BusinessRules.check;

import com.lanhao.care.agent.permission.AgentPermissions;
import com.lanhao.care.agent.prompt.AgentPrompts;
import com.lanhao.care.agent.skill.SkillBundle;
import com.lanhao.care.agent.subagent.EvidenceReviewer;
import com.lanhao.care.agent.tool.PortfolioTool;
import com.lanhao.care.agent.tool.ServiceSnapshotTool;
import com.lanhao.care.domain.identity.Actor;
import com.lanhao.care.infrastructure.storage.RunWorkspace;
import com.lanhao.care.memory.compaction.CompactionPolicy;
import com.lanhao.care.observability.tracing.AgentSpan;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.model.ExecutionConfig;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.harness.agent.DistributedStore;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.filesystem.spec.RemoteFilesystemSpec;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.function.Consumer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/** 每次提问都创建一个独立的助手和临时目录。助手可以查资料，提交申请仍需用户在页面上确认。 */
@Service
public class AgentEngine {
    private final ObjectProvider<DistributedStore> stores;
    private final Path parent;
    private final Environment env;

    /** 读出临时文件的存放位置。需要远程存储时才连接 Redis，方便在本机离线调试。 */
    public AgentEngine(
            Environment env,
            ObjectProvider<DistributedStore> stores,
            @Value("${app.memory.workspace:${java.io.tmpdir}/care-workspaces}") String parent) {
        this.env = env;
        this.stores = stores;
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
        try (var work = RunWorkspace.create(parent)) {
            var bundle = SkillBundle.install(work.path(), release);
            boolean care = "care".equals(release.code()),
                    report = "insights".equals(release.code());
            var toolkit = new Toolkit();
            if (care) toolkit.registerTool(new ServiceSnapshotTool(facts, listener));
            if (release.knowledgeTool())
                toolkit.registerTool(new com.lanhao.care.agent.tool.KnowledgeTool(facts, listener));
            if (report) toolkit.registerTool(new PortfolioTool(facts, listener));
            var builder =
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
                            .disableSessionPersistence()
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
                                                            1500))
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
            var remote = stores.getIfAvailable();
            if (remote != null)
                builder.distributedStore(remote).filesystem(new RemoteFilesystemSpec());
            try (var span = new AgentSpan("care.harness", run);
                    var agent = builder.build()) {
                var context = RuntimeContext.builder().userId(actor.name()).sessionId(run).build();
                var reply =
                        agent.call(new UserMessage(prompt), context).block(Duration.ofSeconds(110));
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
