package com.aftersales.care;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import com.aftersales.care.agent.harness.ModelResolver;
import com.aftersales.care.agent.hook.MeteredModel;
import com.aftersales.care.application.model.CostSettings;
import com.aftersales.care.application.model.CredentialCipher;
import com.aftersales.care.application.model.ModelRepository;
import com.aftersales.care.application.model.ModelSettings;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.observability.metrics.RuntimeMetrics;
import com.aftersales.care.observability.metrics.TokenUsage;
import com.aftersales.care.observability.metrics.UsageLedger;
import com.sun.net.httpserver.HttpServer;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.ChatUsage;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;

class ModelResolverTest {
    private static final Actor CUSTOMER = new Actor("client", "华东钣金", "customer");

    @Test
    void usesConfiguredModelNameAsValueInsteadOfLookingItUpAsAnotherProperty() {
        MockEnvironment env =
                new MockEnvironment()
                        .withProperty("app.agent.api-key", "unit-test-fixture")
                        .withProperty("app.agent.model-name", "dashscope:test-model");

        ModelResolver resolver = resolver(env);
        Model first = resolver.resolve(CUSTOMER, "run-1", "system", "");
        Model second =
                resolver.resolve(new Actor("other", "客户乙", "customer"), "run-2", "system", "");
        assertEquals("test-model", first.getModelName());
        assertNotSame(first, second);
        assertSame(
                ReflectionTestUtils.getField(first, "model"),
                ReflectionTestUtils.getField(second, "model"));
    }

    @Test
    void rejectsUnconfiguredSystemCredentialBeforeBuildingModel() {
        MockEnvironment env =
                new MockEnvironment().withProperty("app.agent.model-name", "test-model");

        IllegalArgumentException error =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> resolver(env).resolve(CUSTOMER, "run-1", "system", ""));
        assertEquals("系统模型未配置", error.getMessage());
    }

    @Test
    void sendsCompatibleRequestsToConfiguredApiPath() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> finish = new AtomicReference<>("stop");
        server.createContext(
                "/",
                exchange -> {
                    path.set(exchange.getRequestURI().getPath());
                    body.set(
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8));
                    byte[] data =
                            """
                {"id":"test","created":1777000000,"model":"contract","object":"chat.completion",
                 "choices":[{"index":0,"message":{"role":"assistant","content":"ok"},"finish_reason":"%s"}],
                 "usage":{"prompt_tokens":10,"completion_tokens":1,"total_tokens":11}}
                """
                                    .formatted(finish.get())
                                    .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, data.length);
                    try (java.io.OutputStream out = exchange.getResponseBody()) {
                        out.write(data);
                    }
                });
        server.start();
        try {
            MockEnvironment env =
                    new MockEnvironment()
                            .withProperty("app.agent.api-key", "contract-test-only")
                            .withProperty("app.agent.model-name", "contract")
                            .withProperty(
                                    "app.agent.base-url",
                                    "http://127.0.0.1:"
                                            + server.getAddress().getPort()
                                            + "/compatible-mode/v1/");
            Model model = resolver(env).resolve(CUSTOMER, "run", "system", "");
            ChatResponse reply =
                    model.stream(
                                    List.of(new UserMessage("hello")),
                                    List.of(),
                                    GenerateOptions.builder().build())
                            .blockLast(Duration.ofSeconds(10));
            assertEquals("/compatible-mode/v1/chat/completions", path.get());
            assertEquals(10, reply.getUsage().getInputTokens());
            com.fasterxml.jackson.databind.ObjectMapper json =
                    new com.fasterxml.jackson.databind.ObjectMapper();
            assertFalse(json.readTree(body.get()).has("enable_thinking"));
            env.setProperty("app.agent.model-name", "deepseek-v4.1-flash-1214");
            Model deepseek = resolver(env).resolve(CUSTOMER, "deep", "system", "");
            deepseek.stream(
                            List.of(new UserMessage("进度")),
                            List.of(),
                            GenerateOptions.builder().build())
                    .blockLast(Duration.ofSeconds(10));

            assertEquals("true", json.readTree(body.get()).path("enable_thinking").asText());
            assertEquals(4096, json.readTree(body.get()).path("max_tokens").asInt());
            env.setProperty("app.agent.max-tokens", "3072");
            env.setProperty("app.agent.dashscope-thinking", "false");
            resolver(env).resolve(CUSTOMER, "quick", "system", "").stream(
                            List.of(new UserMessage("简答")),
                            List.of(),
                            GenerateOptions.builder().build())
                    .blockLast(Duration.ofSeconds(10));
            assertEquals("false", json.readTree(body.get()).path("enable_thinking").asText());
            assertEquals(3072, json.readTree(body.get()).path("max_tokens").asInt());
            finish.set("length");
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            deepseek.stream(
                                            List.of(new UserMessage("不能把半句当成结果")),
                                            List.of(),
                                            GenerateOptions.builder().build())
                                    .blockLast(Duration.ofSeconds(10)));

            env.setProperty("app.agent.base-url", "http://127.0.0.1:1234@invalid.test/v1");
            assertThrows(
                    IllegalArgumentException.class,
                    () -> resolver(env).resolve(CUSTOMER, "run", "system", ""));
        } finally {
            server.stop(0);
        }
    }

    /** 供应商先发出长度上限，再单独发送用量。截断回答不能当作成功，也不能遗失最后一笔计量。 */
    @Test
    void truncatedStreamStillRecordsTrailingUsageExactlyOnce() {
        Model provider = mock(Model.class);
        UsageLedger ledger = mock(UsageLedger.class);
        ChatResponse truncated = ChatResponse.builder().finishReason("length").build();
        ChatResponse usageOnly =
                ChatResponse.builder().usage(new ChatUsage(120, 1500, 1.0)).build();
        when(provider.stream(anyList(), anyList(), any()))
                .thenReturn(Flux.just(truncated, usageOnly));
        MeteredModel wrapped =
                new MeteredModel(
                        mock(ModelRepository.class),
                        ledger,
                        mock(RuntimeMetrics.class),
                        provider,
                        "client",
                        "run",
                        "system",
                        "system",
                        null,
                        null,
                        Long.MAX_VALUE);
        assertThrows(
                IllegalStateException.class,
                () ->
                        wrapped.stream(
                                        List.of(new UserMessage("核对退款")),
                                        List.of(),
                                        GenerateOptions.builder().build())
                                .blockLast(Duration.ofSeconds(5)));
        verify(ledger)
                .finish(
                        anyString(),
                        eq("FAILED"),
                        eq(new TokenUsage(120, 1500, 0, 0)),
                        isNull(),
                        anyLong());
        verify(provider).stream(anyList(), anyList(), any());
    }

    private ModelResolver resolver(MockEnvironment env) {
        return new ModelResolver(
                mock(ModelRepository.class),
                new ModelSettings(env),
                env,
                mock(CredentialCipher.class),
                mock(UsageLedger.class),
                mock(RuntimeMetrics.class),
                new CostSettings(env));
    }
}
