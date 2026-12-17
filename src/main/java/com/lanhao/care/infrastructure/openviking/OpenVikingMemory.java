package com.lanhao.care.infrastructure.openviking;

import static com.lanhao.care.domain.shared.BusinessRules.check;

import com.fasterxml.jackson.databind.JsonNode;
import com.lanhao.care.infrastructure.http.ContextClientFactory;
import com.lanhao.care.memory.longterm.LongTermMemory;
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
        return "viking://~/resources/"
                + env.getRequiredProperty("app.openviking.namespace")
                + "-care";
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

    /** 按资源地址读取摘要、概览或正文。每项最多保留前 1200 个字符。 */
    private String read(String path, String uri) {
        var r =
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
        return limit(r.asText(""), 1200);
    }

    /** 创建保存售后记忆的目录。目录已经存在时继续使用，其他错误交给调用方处理。 */
    private void mkdir(String path) {
        try {
            post("/fs/mkdir", Map.of("uri", path));
        } catch (HttpClientErrorException.Conflict exists) {
            /* 其他请求可能已经建好了这个目录，可以直接使用。 */
        }
    }

    /** 把去除敏感信息的结案记录写入对应设备的目录，等待远端返回处理结果。 文件名包含申请编号和审核版本，同一版本重试时仍写到同一个位置。 */
    public void archive(String device, String file, String body) {
        String dir = directory(device);
        mkdir(root());
        mkdir(dir);
        var result =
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
                                                "replace")),
                                "defer_processing",
                                false,
                                "wait",
                                true));
        check(result.path("conflicts").isEmpty(), "归档冲突");
    }

    /**
     * 先读设备目录的简短摘要（L0），再在这个目录搜索。找到符合命名规则的记录后，读取目录概览（L1）和第一条匹配记录的正文（L2）。
     * 没有合适的记录时只返回摘要。未开启记忆服务或未指定设备时不返回内容。
     */
    public Map<String, String> recall(String device, String query) {
        if (!enabled("openviking") || device.isBlank()) return Map.of();
        String dir = directory(device);
        Map<String, String> facts = new LinkedHashMap<>();
        facts.put("L0", read("abstract", dir));
        JsonNode hits = post("/search/find", Map.of("query", query, "target_uri", dir, "limit", 2));
        for (var hit : hits.path("resources")) {
            String uri = hit.path("uri").asText();
            if (!uri.startsWith(dir + "/")
                    || !uri.substring(dir.length() + 1).matches("[a-f0-9-]{36}\\.md")) continue;
            facts.put("L1", read("overview", dir));
            facts.put("L2", read("read", uri));
            break;
        }
        return facts;
    }
}
