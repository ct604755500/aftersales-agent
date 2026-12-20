package com.aftersales.care.application.conversation;

import static com.aftersales.care.domain.shared.BusinessRules.check;
import static com.aftersales.care.domain.shared.Identifiers.id;
import static com.aftersales.care.observability.tracing.TraceContext.trace;

import com.aftersales.care.agent.context.ServiceContext;
import com.aftersales.care.agent.harness.AgentEngine;
import com.aftersales.care.agent.harness.AgentRelease;
import com.aftersales.care.agent.harness.ModelResolver;
import com.aftersales.care.application.catalog.AgentCatalog;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.memory.conversation.ConversationStore;
import com.aftersales.care.memory.retrieval.EvidenceRetriever;
import com.aftersales.care.observability.metrics.RuntimeMetrics;
import com.aftersales.care.observability.tracing.AgentSpan;
import com.aftersales.care.observability.tracing.RunTrace;
import com.aftersales.care.ontology.model.IntentPlan;
import io.agentscope.core.model.Model;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/** 处理一轮对话。历史记录必须属于当前用户和同一个助手版本，引用设备资料时还要核对设备编号。 */
@Service
@RequiredArgsConstructor
public class ConversationService {
    private final AgentCatalog catalog;
    private final com.aftersales.care.application.catalog.KnowledgeService knowledge;
    private final AgentEngine engine;
    private final ModelResolver models;
    private final ContextAssembler assembler;
    private final ConversationStore turns;
    private final RunTrace records;
    private final EvidenceRetriever evidence;
    private final RuntimeMetrics metrics;
    private final Environment env;
    private final Semaphore slots = new Semaphore(8);

    /** 等待本轮回答完成后返回结果，调用方不需要接收中途的进度通知。 */
    public ChatResult chat(Actor actor, ChatRequest ask) {
        return chat(actor, ask, ignored -> {});
    }

    /**
     * 给本轮提问分配运行编号，便于把整个处理过程和出错位置串起来。
     *
     * @param actor 已登录的用户
     * @param ask 用户的问题、会话编号和选用的助手及模型
     * @param progress 每完成一个阶段就通知调用方，不逐字发送模型回复
     * @return 本次回答、运行编号、识别出的诉求和关联设备
     */
    public ChatResult chat(Actor actor, ChatRequest ask, Consumer<String> progress) {
        return chat(actor, ask, progress, null);
    }

    /** 仅网页流式请求提供正文预览回调。只有收到模型完整结果才保存成功记录，流失败时不自动重试。 */
    public ChatResult chat(
            Actor actor, ChatRequest ask, Consumer<String> progress, Consumer<String> preview) {
        String run = id();
        try (AgentSpan span = new AgentSpan("care.conversation", run)) {
            try {
                return execute(actor, ask, run, progress, preview);
            } catch (RuntimeException failure) {
                AgentSpan.failure();
                throw failure;
            }
        }
    }

    /**
     * 先检查助手和模型的使用权限，核对业务资料，再尝试取得一个运行名额。 规则模式直接用查询结果回答，模型模式还会检索资料并调用模型。两种模式都不会代客户提交申请。
     * 未通过检查或没有空闲名额时不会创建运行记录。开始运行后，即使出错也要释放名额。
     */
    private ChatResult execute(
            Actor actor,
            ChatRequest ask,
            String run,
            Consumer<String> progress,
            Consumer<String> preview) {
        progress.accept("核对会话与权限");
        AgentRelease release = catalog.load(actor, ask.release());
        boolean care = release.code().equals("care"),
                insights = release.code().equals("insights"),
                local = ask.model().equals("rules");
        check(!local || care || insights, "自定义助手需选择真实模型");
        check(
                !"SYSTEM".equals(release.modelPolicy()) || "system".equals(ask.model()),
                "此版本固定使用系统模型");
        if ((care || insights || !release.knowledge().equals("NONE"))
                && !local
                && !ask.model().equals("system")) {
            check(
                    env.getProperty("care.allow-personal-business-models", Boolean.class, true),
                    "当前环境的业务数据仅允许使用系统模型");
        }
        List<Map<String, Object>> history = turns.history(actor, ask.session());
        check(
                history.isEmpty() || history.getFirst().get("release_id").equals(release.id()),
                "切换版本请新建会话");
        if (!release.retainContext()) history = List.of();
        ServiceContext snapshot = assembler.assemble(actor, release.code(), ask, history);
        String device = snapshot.device();
        IntentPlan plan = snapshot.plan();
        check(slots.tryAcquire(), "并发任务已满，请稍后重试");

        long start = System.currentTimeMillis();
        try {
            turns.begin(
                    run,
                    actor,
                    ask,
                    release,
                    care ? plan.intents().toString() : release.title(),
                    device,
                    start);
            if (care) records.plan(run, plan);
            records.step(
                    run,
                    "识别与权限",
                    care ? plan.intents() + " 排除 " + plan.excluded() : release.code(),
                    start);
            records.step(
                    run,
                    "业务快照",
                    care ? (device.isEmpty() ? "未指定设备" : "已复核设备归属") : release.code(),
                    start);
            progress.accept("已完成业务快照");
            String answer = snapshot.answer();
            if (!local) {
                StringBuilder context = composeContext(care, run, device, plan, history);
                String facts = snapshot.facts();
                if (!release.knowledge().equals("NONE")) {
                    progress.accept("检索授权知识");
                    facts = knowledge.retrieve(actor, release, ask.content());
                    records.step(run, "企业知识检索", release.knowledge(), start);
                    context.append(
                            release.knowledgeTool()
                                    ? "\n调用 knowledge_lookup 获取证据，回答注明来源。"
                                    : "\n仅引用以下资料并附编号 " + facts);
                }
                progress.accept("正在调用模型");
                long before = System.currentTimeMillis();
                Model model =
                        models.resolve(actor, run, ask.model(), ask.credential(), preview != null);
                String prompt =
                        context + "\n当前问题 " + ask.content() + "\n" + (care ? "规则提示 " + plan : "");
                answer =
                        engine.answer(
                                release,
                                actor,
                                run,
                                model,
                                facts,
                                prompt,
                                name -> {
                                    progress.accept("查询业务资料 · " + name);
                                    records.step(run, "只读工具", name, start);
                                },
                                preview);
                records.step(run, "HarnessAgent", preview == null ? "完成" : "流式完成", before);
            } else records.step(run, "本地规则", "未调用模型", start);
            long duration = System.currentTimeMillis() - start;
            turns.success(run, answer, duration);
            metrics.chat(local, duration);
            return new ChatResult(run, answer, care ? plan : ChatResult.EMPTY_PLAN, device);
        } catch (Exception e) {
            LoggerFactory.getLogger(getClass())
                    .warn("run={} trace={} type={}", run, trace(), e.getClass().getSimpleName());
            records.step(run, "失败", e.getClass().getSimpleName(), start);
            turns.failed(run, start);
            throw new IllegalArgumentException("运行未完成，请核对模型、凭据、额度与连接。未执行任何售后写入。");
        } finally {
            slots.release();
        }
    }

    /** 把同一设备最近成功的问答按先后顺序交给模型，每条历史回答最多取前 600 个字符。 售后助手还会检索参考资料。当前订单和维修数据由只读工具提供，以免和旧对话混淆。 */
    private StringBuilder composeContext(
            boolean care,
            String run,
            String device,
            IntentPlan plan,
            List<Map<String, Object>> history) {
        StringBuilder text = new StringBuilder(care ? evidence.retrieve(run, device, plan) : "");
        for (Map<String, Object> turn : history.reversed()) {
            if (!device.equals(turn.get("device"))) continue;
            String answer = turn.get("answer").toString();
            text.append("\n历史问题 ")
                    .append(turn.get("question"))
                    .append("\n历史答复 ")
                    .append(answer, 0, Math.min(600, answer.length()));
        }
        return text;
    }
}
