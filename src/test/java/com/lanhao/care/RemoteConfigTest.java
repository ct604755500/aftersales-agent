package com.lanhao.care;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/** 让 Spring Boot 按照启动时的顺序合并配置。只读取属性，不创建数据库连接或发送 HTTP 请求。 */
class RemoteConfigTest {
    @TempDir Path directory;

    /** 默认启动仍然使用 H2。即使机器上有私有文件也不能加载远程密钥或启用长期记忆。 */
    @Test
    void localUsesOnlyEmbeddedDatabase() throws Exception {
        Files.writeString(directory.resolve("private.yml"), "app.openviking.enabled: true\n");
        var env = load(Map.of());
        assertTrue(env.getRequiredProperty("spring.datasource.url").startsWith("jdbc:h2:"));
        assertTrue(env.getRequiredProperty("care.seed", Boolean.class));
        assertFalse(env.containsProperty("app.openviking.enabled"));
        assertFalse(env.containsProperty("app.policy-knowledge.api-key"));
        assertFalse(env.containsProperty("spring.data.redis.host"));
        assertFalse(env.getRequiredProperty("management.health.redis.enabled", Boolean.class));
    }

    /** 不提供私有文件时，主配置也要能独立给出四个服务的地址、超时和工作区设置。 */
    @Test
    void remoteDefaultsBindWithoutPrivateFile() {
        var env = load(Map.of("spring.profiles.active", "remote"));
        var binder = Binder.get(env);
        var db = binder.bind("spring.datasource", DataSourceProperties.class).get();
        assertEquals("jdbc:postgresql://192.168.56.10:5432/complaint_assistant", db.getUrl());
        assertEquals("org.postgresql.Driver", db.getDriverClassName());
        assertEquals(
                "SET search_path TO care",
                env.getRequiredProperty("spring.datasource.hikari.connection-init-sql"));
        assertFalse(env.getRequiredProperty("care.seed", Boolean.class));
        var redis = binder.bind("spring.data.redis", RedisProperties.class).get();
        assertEquals("127.0.0.1", redis.getHost());
        assertEquals(16379, redis.getPort());
        assertEquals(0, redis.getDatabase());
        assertEquals(Duration.ofSeconds(2), redis.getTimeout());
        assertEquals(Duration.ofSeconds(2), redis.getConnectTimeout());
        assertTrue(env.getRequiredProperty("management.health.redis.enabled", Boolean.class));
        assertEquals(
                "complaint-assistant:conversation:",
                env.getRequiredProperty("app.memory.key-prefix"));
        assertTrue(
                env.getRequiredProperty("app.memory.workspace")
                        .endsWith("/complaint-assistant-workspace"));
        assertFalse(env.getRequiredProperty("app.openviking.enabled", Boolean.class));
        assertEquals("http://127.0.0.1:1933", env.getRequiredProperty("app.openviking.base-url"));
        assertEquals("complaint-assistant", env.getRequiredProperty("app.openviking.namespace"));
        assertTrue(env.getRequiredProperty("app.policy-knowledge.enabled", Boolean.class));
        assertEquals(
                "http://127.0.0.1:18080/api/v1",
                env.getRequiredProperty("app.policy-knowledge.base-url"));
        assertEquals(3, env.getRequiredProperty("app.policy-knowledge.top-k", Integer.class));
        assertEquals(0.6, env.getRequiredProperty("app.policy-knowledge.min-score", Double.class));
        for (String field :
                new String[] {
                    "spring.datasource.password",
                    "spring.data.redis.password",
                    "app.openviking.api-key",
                    "app.policy-knowledge.api-key",
                    "app.policy-knowledge.knowledge-base-id"
                }) {
            assertTrue(env.getRequiredProperty(field).isBlank(), field);
        }
    }

    /** 换机时可以直接通过环境变量启用记忆并提供连接凭据，不依赖开发者电脑里的私有文件。 */
    @Test
    void remoteOverridesWithoutPrivateFile() {
        var env =
                load(
                        Map.of(
                                "spring.profiles.active",
                                "remote",
                                "SPRING_DATASOURCE_USERNAME",
                                "db-user",
                                "SPRING_DATASOURCE_PASSWORD",
                                "db-test",
                                "REDIS_PASSWORD",
                                "redis-test",
                                "OPENVIKING_ENABLED",
                                "true",
                                "OPENVIKING_API_KEY",
                                "memory-test",
                                "WEKNORA_API_KEY",
                                "search-test",
                                "WEKNORA_KNOWLEDGE_BASE_ID",
                                "kb-test",
                                "WEKNORA_BASE_URL",
                                "http://localhost:8080/api/v1"));
        assertEquals("db-user", env.getRequiredProperty("spring.datasource.username"));
        assertEquals("db-test", env.getRequiredProperty("spring.datasource.password"));
        assertEquals("redis-test", env.getRequiredProperty("spring.data.redis.password"));
        assertTrue(env.getRequiredProperty("app.openviking.enabled", Boolean.class));
        assertEquals("memory-test", env.getRequiredProperty("app.openviking.api-key"));
        assertEquals("search-test", env.getRequiredProperty("app.policy-knowledge.api-key"));
        assertEquals("kb-test", env.getRequiredProperty("app.policy-knowledge.knowledge-base-id"));
        assertEquals(
                "http://localhost:8080/api/v1",
                env.getRequiredProperty("app.policy-knowledge.base-url"));
    }

    /** 复用旧格式文件时，私有配置覆盖默认值，命令行指定的虚拟机地址优先。 */
    @Test
    void existingPrivateSettingsStillWork() throws Exception {
        Files.writeString(
                directory.resolve("private.yml"),
                """
                spring.datasource.username: private-user
                spring.data.redis.port: 16380
                app.openviking.base-url: http://localhost:1933
                app.policy-knowledge.knowledge-base-id: demo-library
                """);
        var env =
                load(
                        Map.of(
                                "spring.profiles.active",
                                "remote",
                                "app.openviking.base-url",
                                "http://vm:1933"));
        assertEquals("private-user", env.getRequiredProperty("spring.datasource.username"));
        assertEquals(16380, env.getRequiredProperty("spring.data.redis.port", Integer.class));
        assertEquals("http://vm:1933", env.getRequiredProperty("app.openviking.base-url"));
        assertEquals(
                "demo-library", env.getRequiredProperty("app.policy-knowledge.knowledge-base-id"));
    }

    /** 隔离系统环境和私有文件。测试用的虚拟凭据不会读取或覆盖真实服务的连接信息。 */
    private ConfigurableEnvironment load(Map<String, Object> overrides) {
        try (var context = new GenericApplicationContext()) {
            var env = context.getEnvironment();
            var sources = env.getPropertySources();
            sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
            sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
            var properties = new HashMap<>(overrides);
            properties.put("spring.config.location", "classpath:/application.yml");
            properties.put("java.io.tmpdir", directory.toString());
            properties.put(
                    "CARE_PRIVATE_CONFIG", directory.resolve("private.yml").toUri().toString());
            sources.addFirst(new MapPropertySource("test", properties));
            new ConfigDataApplicationContextInitializer().initialize(context);
            return env;
        }
    }
}
