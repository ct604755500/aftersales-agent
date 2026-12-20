package com.aftersales.care.architecture;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** 从编译后的类检查各层实际使用了哪些依赖。即使代码直接写完整类名或由 Lombok 生成构造器，也能发现跨层调用。 */
class LayeringTest {
    /** 检查各层是否只调用架构允许使用的代码。 */
    @Test
    void enforceBoundaries() throws IOException {
        Path base = Path.of("target/classes/com/aftersales/care");
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(base)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                String name = base.relativize(file).toString().replace('\\', '/');
                if (!name.contains("/") && !name.equals("CareApplication.class"))
                    violations.add("根包混入业务类 " + name);
                String constants =
                        Files.readString(file, java.nio.charset.StandardCharsets.ISO_8859_1);
                if (!name.startsWith("infrastructure/"))
                    deny(
                            name,
                            constants,
                            violations,
                            "org/springframework/jdbc/",
                            "java/sql/",
                            "java/net/http/",
                            "redis/clients/",
                            "org/springframework/web/client/");
                if (!name.startsWith("api/"))
                    deny(
                            name,
                            constants,
                            violations,
                            "org/springframework/web/bind/annotation/",
                            "jakarta/servlet/",
                            "com/aftersales/care/api/");
                if (name.startsWith("domain/"))
                    deny(
                            name,
                            constants,
                            violations,
                            "org/springframework/",
                            "io/agentscope/",
                            "com/aftersales/care/application/",
                            "com/aftersales/care/infrastructure/",
                            "com/aftersales/care/workflow/");
                if (name.startsWith("api/"))
                    deny(
                            name,
                            constants,
                            violations,
                            "io/agentscope/",
                            "com/aftersales/care/infrastructure/",
                            "org/springframework/transaction/",
                            "Repository;");
            }
        }
        assertTrue(violations.isEmpty(), String.join("\n", violations));
    }

    private static void deny(
            String source, String content, List<String> errors, String... forbidden) {
        for (String ref : forbidden) if (content.contains(ref)) errors.add(source + " -> " + ref);
    }
}
