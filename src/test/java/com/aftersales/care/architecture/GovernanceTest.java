package com.aftersales.care.architecture;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** 检查历史数据库脚本、开发规范和打包资源，防止误改已执行的脚本或提交私密配置。 */
class GovernanceTest {
    /** 核对历史迁移脚本的校验值，防止已执行的脚本被意外改写。 */
    @Test
    void historicalMigrationsRequireExplicitReview() throws Exception {
        Path root = Path.of("src/main/resources/db/migration");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        List<String> lines = Files.readAllLines(Path.of("tools/migrations.sha256"));
        try (Stream<Path> files = Files.list(root)) {
            assertEquals(lines.size(), files.filter(p -> p.toString().endsWith(".sql")).count());
        }
        HashSet<String> names = new HashSet<String>();
        for (String line : lines) {
            String[] pair = line.split("  ", 2);
            assertTrue(pair[1].matches("V[1-9][0-9]*__[a-z0-9_]+\\.sql"));
            assertTrue(names.add(pair[1]));
            String sql = Files.readString(root.resolve(pair[1])).replace("\r\n", "\n");
            assertEquals(
                    pair[0],
                    HexFormat.of().formatHex(digest.digest(sql.getBytes(StandardCharsets.UTF_8))),
                    pair[1]);
            assertFalse(
                    sql.matches(
                            "(?is).*\\b(drop\\s+(schema|database|table)|truncate\\s+table)\\b.*"),
                    pair[1]);
        }
    }

    /** 检查项目约定的开发技能和验收记录是否仍能从约定位置找到。 */
    @Test
    void developmentSkillsAndEvidenceStayDiscoverable() throws Exception {
        String rules = Files.readString(Path.of("AGENTS.md"));
        for (String skill :
                List.of(
                        "requirements-analysis",
                        "change-impact-analysis",
                        "coding-guidelines",
                        "systematic-debugging",
                        "test-design",
                        "regression-testing",
                        "code-review",
                        "verification-before-completion",
                        "agent-coding")) {
            String body = Files.readString(Path.of(".agents/skills", skill, "SKILL.md"));
            assertTrue(
                    body.contains("name: " + skill)
                            && body.contains("description:")
                            && rules.contains(skill),
                    skill);
        }
        for (String file :
                List.of("engineering.md", "delivery.md", "plan-replay.tsv", "plan-gap-audit.md")) {
            assertTrue(rules.contains(file) && Files.size(Path.of("docs", file)) > 80, file);
        }
    }

    /** 检查应用资源中是否混入了本机私有配置或凭据。 */
    @Test
    void noPrivateMaterialInResources() throws Exception {
        Pattern secret =
                java.util.regex.Pattern.compile(
                        "(?im)-----BEGIN [ A-Z]*PRIVATE KEY-----|\\bsk-[a-zA-Z0-9_-]{24,}|^\\s*(?:api-key|master-key|password)\\s*:\\s*['\"]?[A-Za-z0-9_/+=-]{5,}");
        try (Stream<Path> paths = Files.walk(Path.of("src/main/resources"))) {
            for (Path file : paths.filter(Files::isRegularFile).toList()) {
                String name = file.getFileName().toString();
                assertFalse(name.matches(".*\\.(key|pem|p12|db|clixml)"), name);
                if (name.matches(".*\\.(sql|ttl|java|yml|yaml|properties|html|md|js|json)"))
                    assertFalse(secret.matcher(Files.readString(file)).find(), name);
            }
        }
    }
}
