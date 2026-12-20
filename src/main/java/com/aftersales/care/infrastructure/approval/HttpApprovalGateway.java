package com.aftersales.care.infrastructure.approval;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.workflow.integration.ApprovalGateway;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 向企业审批系统提交申请并查询结果。网络超时时，审批可能已经创建，重试前要先查原申请。 */
@Component
public class HttpApprovalGateway implements ApprovalGateway {
    private final String url, token;
    private final ObjectMapper json;
    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    /** 读取部署时配置的审批地址和访问令牌，供后续查询或发起审批使用。 */
    public HttpApprovalGateway(
            @Value("${care.workflow.url}") String url,
            @Value("${care.workflow.token}") String token,
            ObjectMapper json) {
        this.url = url;
        this.token = token;
        this.json = json;
    }

    /** 检查地址和令牌，为每次审批请求设置身份验证和 8 秒超时。 */
    private HttpRequest.Builder request(String path) {
        check(
                (url.startsWith("https://") || url.startsWith("http://127.0.0.1:"))
                        && !token.isBlank(),
                "检查流程连接");
        return HttpRequest.newBuilder(URI.create(url + path))
                .timeout(Duration.ofSeconds(8))
                .header("Authorization", "Bearer " + token);
    }

    /** 先按业务编号查询审批。只有对方明确返回 404 且本地从未收到流程编号时，才尝试创建。 创建时沿用原业务编号，审批系统也必须保证同一个编号只创建一次。 */
    @Override
    public Result sync(String key, String cid, String task, boolean started) throws Exception {
        HttpResponse<String> response =
                http.send(
                        request("/by-business-key/" + key).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 404 && !started) {
            String payload =
                    json.writeValueAsString(
                            Map.of("businessKey", key, "businessId", cid, "processKey", task));
            response =
                    http.send(
                            request("")
                                    .header("Idempotency-Key", key)
                                    .header("Content-Type", "application/json")
                                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());
        }
        check(response.statusCode() / 100 == 2, "审批接口不可用");
        Result result = json.readValue(response.body(), Result.class);
        check(
                key.equals(result.businessKey())
                        && result.instanceId() != null
                        && !result.instanceId().isBlank()
                        && Set.of("PENDING", "APPROVED", "REJECTED").contains(result.status()),
                "外部结果不匹配");
        return result;
    }
}
