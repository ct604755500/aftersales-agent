package com.aftersales.care.infrastructure.openviking;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.infrastructure.http.ContextClientFactory;
import com.aftersales.care.memory.longterm.LongTermMemory;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

/** 按设备分别存放和读取售后记忆。搜索结果还要核对目录和文件名，避免读到另一台设备的记录。 */
@Component
@RequiredArgsConstructor
public class OpenVikingMemory implements LongTermMemory {
    private static final String ARCHIVE_NAME =
            "[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}\\.md";
    private final ContextClientFactory clients;
    private final Environment env;

    /** 检查配置是否启用了远程记忆服务，未配置时默认关闭。 */
    boolean enabled(String prefix) {
        return env.getProperty("app." + prefix + ".enabled", Boolean.class, false);
    }

    /** 截短过长的记忆内容，给本轮问题和其他资料留出空间。 */
    static String limit(String text, int length) {
        return text.substring(0, Math.min(length, text.length()));
    }

    /** 在当前应用的存储空间下确定售后记忆的起始目录。 */
    private String root() {
        String user = env.getRequiredProperty("app.openviking.user");
        String namespace = env.getRequiredProperty("app.openviking.namespace");
        check(
                user.matches("[a-zA-Z0-9_-]{1,64}") && namespace.matches("[a-zA-Z0-9_-]{1,80}"),
                "记忆空间配置无效");
        return "viking://user/" + user + "/resources/" + namespace;
    }

    /** 检查设备编号的长度和字符，防止有人把目录路径当成设备编号传入。 */
    private String directory(String device) {
        check(device.matches("[A-Za-z0-9_-]{1,40}"), "设备路径不合法");
        return root() + "/" + device;
    }

    /** 先检查 OpenViking 是否处理成功，再取出返回的数据，避免把报错内容当成售后记录。 */
    private JsonNode require(JsonNode response) {
        check(response != null && "ok".equals(response.path("status").asText()), "OpenViking 返回异常");
        return response.path("result");
    }

    /** 向 OpenViking 的指定接口发送请求并检查处理结果。 */
    private JsonNode post(String path, Object data) {
        return require(
                clients.client("openviking")
                        .post()
                        .uri("/api/v1" + path)
                        .body(data)
                        .retrieve()
                        .body(JsonNode.class));
    }

    /** 按资源地址读取摘要、概览或正文。归档核对使用全文，提供给模型前再限制长度。 */
    private String read(String path, String uri) {
        JsonNode r =
                require(
                        clients.client("openviking")
                                .get()
                                .uri(
                                        b ->
                                                b.path("/api/v1/content/" + path)
                                                        .queryParam("uri", "{uri}")
                                                        .build(uri))
                                .retrieve()
                                .body(JsonNode.class));
        return r.asText("");
    }

    /** 创建保存售后记忆的目录。目录已经存在时继续使用，其他错误交给调用方处理。 */
    private void mkdir(String path) {
        try {
            post("/fs/mkdir", Map.of("uri", path));
        } catch (HttpClientErrorException.Conflict exists) {
            /* 其他请求可能已经建好了这个目录，可以直接使用。 */
        }
    }

    /** 审核后按设备和申请版本写入结案记录，回读正文后才允许标记归档。摘要及向量异步生成，同一版本重试使用原路径。 */
    public void archive(String device, String file, String body) {
        check(enabled("openviking"), "未启用长期记忆");
        check(file != null && file.matches(ARCHIVE_NAME), "归档文件编号无效");
        String dir = directory(device);
        mkdir(root());
        mkdir(dir);
        JsonNode result =
                post(
                        "/content/batch-write",
                        Map.of(
                                "root_uri",
                                dir,
                                "operations",
                                List.of(
                                        Map.of(
                                                "uri",
                                                dir + "/" + file,
                                                "content",
                                                body,
                                                "mode",
                                                "upsert")),
                                "defer_processing",
                                false,
                                "wait",
                                false));
        check(result.path("conflicts").isEmpty(), "归档冲突");
        check(body.equals(read("read", dir + "/" + file)), "归档正文尚未写入，请核对后重试");
    }

    /** 摘要和索引可能晚于原文生成。未生成时忽略服务返回的目录标题和占位提示，继续读取其他层，鉴权和连接故障交给调用方记录。 */
    private void addIfReady(Map<String, String> facts, String level, String operation, String uri) {
        try {
            String value = read(operation, uri);
            if (!"L2".equals(level)
                    && (value.strip().equals("# " + uri.substring(uri.lastIndexOf('/') + 1))
                            || value.contains("[Directory abstract is not ready]")
                            || value.contains("[Directory overview is not ready]"))) return;
            if (!value.isBlank()) facts.put(level, limit(value, 1200));
        } catch (HttpClientErrorException.NotFound pending) {
            // 该层暂无资料，不能用其他设备的记录代替。
        }
    }

    /**
     * 先读设备目录的简短摘要（L0），再在这个目录搜索。找到符合命名规则的记录后，读取目录概览（L1）和第一条匹配记录的正文（L2）。
     * 没有合适的记录时只返回摘要。未开启记忆服务或未指定设备时不返回内容。
     */
    public Map<String, String> recall(String device, String query) {
        if (!enabled("openviking") || device.isBlank()) return Map.of();
        String dir = directory(device);
        Map<String, String> facts = new LinkedHashMap<>();
        addIfReady(facts, "L0", "abstract", dir);
        JsonNode hits =
                post(
                        "/search/find",
                        Map.of("query", query, "target_uri", dir, "limit", 5, "level", 2));
        for (JsonNode hit : hits.path("resources")) {
            String uri = hit.path("uri").asText();
            if (!uri.startsWith(dir + "/")
                    || !uri.substring(dir.length() + 1).matches(ARCHIVE_NAME)) continue;
            addIfReady(facts, "L1", "overview", dir);
            addIfReady(facts, "L2", "read", uri);
            break;
        }
        return facts;
    }
}
