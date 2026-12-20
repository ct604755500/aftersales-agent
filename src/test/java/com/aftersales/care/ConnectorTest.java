package com.aftersales.care;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

import com.aftersales.care.agent.harness.ModelResolver;
import com.aftersales.care.application.conversation.ChatRequest;
import com.aftersales.care.application.conversation.ChatResult;
import com.aftersales.care.application.conversation.ConversationService;
import com.aftersales.care.application.model.KeyForm;
import com.aftersales.care.application.model.ModelForm;
import com.aftersales.care.application.model.ModelService;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.evaluation.dataset.ModelScenario;
import com.aftersales.care.evaluation.runner.ModelEvaluator;
import com.aftersales.care.infrastructure.approval.HttpApprovalGateway;
import com.aftersales.care.infrastructure.http.ContextClientFactory;
import com.aftersales.care.infrastructure.openviking.OpenVikingMemory;
import com.aftersales.care.infrastructure.weknora.WeKnoraSearch;
import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.math.BigDecimal;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.*;

/** 用本机模拟服务接收请求，检查模型调用、知识检索、审批和记忆读写时发送与收到的数据。 */
@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:protocol;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "care.master-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            "care.job-delay=360000"
        })
class ConnectorTest {
    static HttpServer server;
    static String base;
    static final AtomicInteger created = new AtomicInteger(), calls = new AtomicInteger();
    static final AtomicReference<String> auth = new AtomicReference<>();

    @DynamicPropertySource
    static void setup(DynamicPropertyRegistry registry) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        registry.add("care.endpoints.api.openai.com", () -> base + "/v1");
        server.createContext(
                "/",
                exchange -> {
                    String path = exchange.getRequestURI().getPath();
                    String body = new String(exchange.getRequestBody().readAllBytes(), UTF_8);
                    int status = 200;
                    String data;
                    switch (path) {
                        case "/v1/chat/completions" -> {
                            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                            boolean knowledge = "Bearer knowledge-contract".equals(auth.get());
                            boolean evaluation =
                                    knowledge || "Bearer evaluation-credential".equals(auth.get());
                            int n =
                                    evaluation
                                            ? (body.contains("call_1") ? 2 : 1)
                                            : calls.incrementAndGet();
                            String msg =
                                    n == 1
                                            ? """
 {"role":"assistant","content":null,"tool_calls":[{"id":"call_1","type":"function","function":{"name":"service_snapshot","arguments":"{}"}}]}
 """
                                            : "{\"role\":\"assistant\",\"content\":\""
                                                    + (body.contains("LH-003")
                                                            ? "found"
                                                            : "missing")
                                                    + "\"}";
                            if (knowledge)
                                msg = msg.replace("service_snapshot", "knowledge_lookup");
                            data =
                                    """
 {"id":"chatcmpl-1","created":1777000000,"model":"contract","object":"chat.completion","choices":[{"index":0,"message":%s,"finish_reason":"%s"}],"usage":{"prompt_tokens":40,"completion_tokens":2,"total_tokens":42}}
 """
                                            .formatted(msg, n == 1 ? "tool_calls" : "stop");
                        }
                        case "/flow/by-business-key/abc", "/flow" -> {
                            if (path.equals("/flow")) created.incrementAndGet();
                            else if (created.get() == 0) status = 404;
                            data =
                                    "{\"businessKey\":\"abc\",\"instanceId\":\"W1\",\"status\":\"APPROVED\"}";
                        }
                        case "/knowledge-search" ->
                                data =
                                        "{\"success\":true,\"data\":[{\"score\":0.9,\"knowledge_id\":\"K1\",\"content\":\"policy\"}]}";
                        case "/api/v1/search/find" ->
                                data =
                                        "{\"status\":\"ok\",\"result\":{\"resources\":[{\"uri\":\"viking://user/investigator/resources/test/LH-003/01234567-0123-0123-0123-012345678901.md\"}]}}";
                        case "/api/v1/content/abstract",
                                "/api/v1/content/overview",
                                "/api/v1/content/read" -> {
                            String resource = exchange.getRequestURI().getQuery();
                            boolean pending =
                                    resource.contains("LH-004") || resource.contains("LH-005");
                            String value =
                                    pending
                                            ? (path.endsWith("abstract")
                                                    ? (resource.contains("LH-004")
                                                            ? "# LH-004"
                                                            : "# LH-005 [Directory abstract is not ready]")
                                                    : "[Directory overview is not ready]")
                                            : path;
                            data = "{\"status\":\"ok\",\"result\":\"" + value + "\"}";
                        }
                        case "/api/v1/fs/mkdir", "/api/v1/content/batch-write" ->
                                data = "{\"status\":\"ok\",\"result\":{\"conflicts\":[]}}";
                        default -> {
                            status = 400;
                            data = "{}";
                        }
                    }
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    byte[] bytes = data.getBytes(UTF_8);
                    exchange.sendResponseHeaders(status, bytes.length);
                    try (OutputStream o = exchange.getResponseBody()) {
                        o.write(bytes);
                    }
                });
        server.start();
    }

    @AfterAll
    static void stop() {
        if (server != null) server.stop(0);
    }

    @Autowired ModelEvaluator evaluator;
    @Autowired ModelService models;
    @Autowired ModelResolver resolver;
    @Autowired ConversationService chat;
    @Autowired JdbcTemplate db;

    @Autowired com.aftersales.care.application.catalog.AgentCatalog catalog;
    @Autowired com.aftersales.care.application.catalog.ReleaseService releases;
    @Autowired com.aftersales.care.application.catalog.KnowledgeService knowledge;

    /** 检查知识发布后，工作人员和客户分别能查到哪些内容。 */
    @Test
    void knowledgeReleaseContract() {
        Actor admin = new Actor("admin", "售后服务中心", "admin");
        Actor staff = new Actor("service", "售后服务中心", "staff");
        Actor customer = new Actor("client", "华东钣金", "customer");
        knowledge.add(admin, "服务手册", "核对设备 LH-003");
        String doc = knowledge.list(admin).getFirst().get("id").toString();
        catalog.publish(
                admin,
                new com.aftersales.care.application.catalog.AgentDefinition(
                        "manual",
                        "手册助手",
                        "引用资料",
                        "核对手册",
                        "INTERNAL",
                        "SELECT",
                        true,
                        true,
                        true,
                        true));
        String release =
                db.queryForObject("select id from agent_release where code='manual'", String.class);
        for (String name : List.of("contract", "blocked"))
            models.create(
                    admin,
                    new ModelForm("api.openai.com", name, BigDecimal.ONE, BigDecimal.TEN, 1000));
        String profile =
                db.queryForObject(
                        "select id from model_profile where owner_name='admin' and model='contract'",
                        String.class);
        String blocked =
                db.queryForObject(
                        "select id from model_profile where owner_name='admin' and model='blocked'",
                        String.class);
        models.save(
                admin,
                new KeyForm(
                        "knowledge",
                        "api.openai.com",
                        "knowledge-contract",
                        profile,
                        System.currentTimeMillis() + 600000));
        String ref =
                db.queryForObject(
                        "select id from credential where owner_name='admin'", String.class);
        assertThrows(
                IllegalArgumentException.class, () -> resolver.resolve(admin, "bad", blocked, ref));
        ChatResult result =
                chat.chat(admin, new ChatRequest(release, "qa-manual", "", "服务手册", profile, ref));
        assertEquals("found", result.answer());
        assertEquals(
                1,
                db.queryForObject(
                        "select count(*) from run_step where run_id=? and outcome='knowledge_lookup'",
                        Integer.class,
                        result.run()));
        Actor technical = new Actor("technical", "售后服务中心", "technical");
        assertThrows(IllegalArgumentException.class, () -> releases.submit(admin, release));
        assertTrue(
                evaluator
                        .evaluate(
                                admin,
                                new ModelScenario(
                                        release,
                                        profile,
                                        ref,
                                        "",
                                        "服务手册",
                                        "found",
                                        "missing",
                                        "knowledge_lookup",
                                        1,
                                        30000))
                        .passed());
        releases.submit(admin, release);
        assertThrows(IllegalArgumentException.class, () -> releases.submit(admin, release));
        assertEquals(release, releases.queue(technical).getFirst().get("id"));
        assertThrows(
                IllegalArgumentException.class, () -> releases.decide(admin, release, true, "同意"));
        releases.decide(technical, release, true, "已核验只读工具和知识授权");
        assertThrows(
                IllegalArgumentException.class,
                () -> releases.decide(technical, release, true, "同意"));
        assertFalse(catalog.load(staff, release).draft());
        assertEquals(
                "APPROVED",
                catalog.agents(admin).stream()
                        .filter(r -> release.equals(r.get("id")))
                        .findFirst()
                        .orElseThrow()
                        .get("outcome"));
        catalog.publish(
                admin,
                new com.aftersales.care.application.catalog.AgentDefinition(
                        "manual",
                        "第二稿",
                        "引用资料",
                        "核对手册",
                        "INTERNAL",
                        "SELECT",
                        true,
                        true,
                        true,
                        false));
        String rejected =
                db.queryForObject(
                        "select id from agent_release where code='manual' and revision=2",
                        String.class);
        assertThrows(IllegalArgumentException.class, () -> catalog.load(staff, rejected));
        chat.chat(admin, new ChatRequest(rejected, "qa-manual2", "", "服务手册", profile, ref));
        assertTrue(
                evaluator
                        .evaluate(
                                admin,
                                new ModelScenario(
                                        rejected,
                                        profile,
                                        ref,
                                        "",
                                        "服务手册",
                                        "found",
                                        "missing",
                                        "knowledge_lookup",
                                        1,
                                        30000))
                        .passed());
        releases.submit(admin, rejected);
        releases.decide(technical, rejected, false, "补充知识引用规范");
        assertThrows(IllegalArgumentException.class, () -> catalog.load(staff, rejected));
        assertFalse(catalog.load(staff, release).draft());
        assertThrows(IllegalArgumentException.class, () -> catalog.load(customer, release));
        assertThrows(IllegalArgumentException.class, () -> knowledge.retire(staff, doc));
        knowledge.retire(admin, doc);
        assertFalse(
                knowledge.retrieve(staff, catalog.load(staff, release), "服务手册").contains("LH-003"));
        db.update("update credential set expires_at=0 where id=?", ref);
        assertThrows(
                IllegalArgumentException.class, () -> resolver.resolve(admin, "bad", profile, ref));
    }

    /** 让模拟模型发起工具调用，再检查系统记录的调用次数和费用。 */
    @Test
    void modelToolAndBilling() throws Exception {
        Actor a = new Actor("client", "华东钣金", "customer");
        models.save(a, new KeyForm("test", "api.openai.com", "test-credential"));
        models.create(
                a, new ModelForm("api.openai.com", "contract", BigDecimal.ONE, BigDecimal.TEN, 80));
        String key =
                db.queryForObject(
                        "select id from credential where owner_name='client'", String.class);
        String profile =
                db.queryForObject(
                        "select id from model_profile where owner_name='client'", String.class);
        assertFalse(
                db.queryForObject(
                                "select ciphertext from credential where owner_name='client'",
                                String.class)
                        .contains("test-credential"));
        assertThrows(
                IllegalArgumentException.class,
                () -> resolver.resolve(new Actor("other", "新远制造", "customer"), "a", profile, key));
        String release =
                db.queryForObject("select id from agent_release where code='care'", String.class);
        ChatResult result =
                chat.chat(
                        a, new ChatRequest(release, "session-001", "LH-003", "查询进度", profile, key));
        assertEquals("found", result.answer());
        assertEquals(2, calls.get());
        assertEquals("Bearer test-credential", auth.get());
        for (int i = 0;
                i < 50
                        && db.queryForObject(
                                        "select count(*) from invocation where owner_name='client' and status='OK'",
                                        Integer.class)
                                != 2;
                i++) Thread.sleep(40);
        assertEquals(
                84,
                db.queryForObject(
                        "select sum(input_tokens+output_tokens) from invocation where owner_name='client'",
                        Integer.class));
        assertEquals(
                0,
                new BigDecimal("0.000120")
                        .compareTo(
                                db.queryForObject(
                                        "select sum(cost) from invocation where owner_name='client'",
                                        BigDecimal.class)));
        assertEquals(
                1,
                db.queryForObject(
                        "select count(*) from run_step where outcome='service_snapshot' and run_id in (select id from conversation_turn where owner_name='client')",
                        Integer.class));
        models.disable(a, key);
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(a, "x", profile, key));
    }

    /** 模型评测要实际调用业务工具，评测用量与日常对话用量分开记录。 */
    @Test
    void modelEvaluationUsesRealToolPathAndIsolatedBilling() {
        Actor staff = new Actor("service", "售后服务中心", "staff");
        models.save(staff, new KeyForm("evaluation", "api.openai.com", "evaluation-credential"));
        models.create(
                staff,
                new ModelForm("api.openai.com", "contract", BigDecimal.ONE, BigDecimal.TEN, 1000));
        String key =
                db.queryForObject(
                        "select id from credential where owner_name='service'", String.class);
        String model =
                db.queryForObject(
                        "select id from model_profile where owner_name='service'", String.class);
        String release =
                db.queryForObject("select id from agent_release where code='care'", String.class);
        ModelScenario test =
                new ModelScenario(
                        release,
                        model,
                        key,
                        "LH-003",
                        "查询进度",
                        "found",
                        "missing",
                        "service_snapshot",
                        1,
                        30000);
        assertThrows(
                IllegalArgumentException.class,
                () -> evaluator.evaluate(new Actor("client", "华东钣金", "customer"), test));
        assertTrue(evaluator.evaluate(staff, test).passed());
        List<Map<String, Object>> results = evaluator.results(staff);
        assertEquals(1, results.size());
        assertEquals(1, ((Number) results.getFirst().get("calls")).intValue());
        assertEquals(84, ((Number) results.getFirst().get("tokens")).intValue());
        Object staffRun = results.getFirst().get("run_id");
        assertNotNull(staffRun);
        List<Map<String, Object>> adminResults =
                evaluator.results(new Actor("admin", "售后服务中心", "admin"));
        assertTrue(adminResults.stream().noneMatch(row -> staffRun.equals(row.get("run_id"))));
        assertTrue(adminResults.stream().allMatch(row -> "admin".equals(row.get("owner_name"))));
    }

    /** 同一申请重复同步审批进度时，应查到同一个外部流程编号。 */
    @Test
    void workflow() throws Exception {
        HttpApprovalGateway bridge =
                new HttpApprovalGateway(base + "/flow", "dummy", new ObjectMapper());
        assertEquals("W1", bridge.sync("abc", "order", "refund", false).instanceId());
        assertEquals("W1", bridge.sync("abc", "order", "refund", false).instanceId());
        assertEquals(1, created.get());
    }

    /** 用本地模拟服务检查上下文的保存和召回过程。 */
    @Test
    void context() {
        MockEnvironment env =
                new MockEnvironment()
                        .withProperty("app.openviking.enabled", "true")
                        .withProperty("app.openviking.namespace", "test")
                        .withProperty("app.openviking.user", "investigator")
                        .withProperty("app.openviking.account", "quality-lab")
                        .withProperty("app.policy-knowledge.enabled", "true")
                        .withProperty("app.policy-knowledge.knowledge-base-id", "kb");
        for (String key : List.of("openviking", "policy-knowledge")) {
            env.setProperty("app." + key + ".base-url", base);
            env.setProperty("app." + key + ".api-key", "test-key");
        }
        ContextClientFactory clients = new ContextClientFactory(env);
        OpenVikingMemory sources = new OpenVikingMemory(clients, env);
        WeKnoraSearch policies = new WeKnoraSearch(clients, env);
        assertEquals("K1 policy", policies.policy("query"));
        assertEquals(Set.of("L0", "L1", "L2"), sources.recall("LH-003", "query").keySet());
        assertTrue(sources.recall("LH-004", "query").isEmpty());
        assertTrue(sources.recall("LH-005", "query").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> sources.recall("../other", "query"));
        assertThrows(
                IllegalArgumentException.class,
                () -> sources.archive("LH-003", "../other.md", "内容"));
        sources.archive(
                "LH-003", "01234567-0123-0123-0123-012345678901.md", "/api/v1/content/read");
        assertThrows(
                IllegalArgumentException.class,
                () -> sources.archive("LH-003", "01234567-0123-0123-0123-012345678901.md", "不同内容"));
    }
}
