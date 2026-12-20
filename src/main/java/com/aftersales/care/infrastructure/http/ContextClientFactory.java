package com.aftersales.care.infrastructure.http;

import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** 为知识库和长期记忆服务分别创建 HTTP 客户端，避免混用地址和访问凭证。 */
@Component
@RequiredArgsConstructor
public class ContextClientFactory {
    private final Environment env;

    /** 分别从服务端配置读取知识库和长期记忆服务的地址、身份凭证及超时时间，创建对应的请求客户端。 */
    public RestClient client(String name) {
        String p = "app." + name + ".";
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(3000);
        f.setReadTimeout(
                org.springframework.boot.convert.DurationStyle.detectAndParse(
                        env.getProperty(p + "timeout", "5s")));
        RestClient.Builder builder = RestClient.builder();
        if ("openviking".equals(name)) {
            builder.defaultHeader("X-OpenViking-Account", env.getRequiredProperty(p + "account"));
            builder.defaultHeader("X-OpenViking-User", env.getRequiredProperty(p + "user"));
        }
        return builder.requestFactory(f)
                .baseUrl(env.getRequiredProperty(p + "base-url"))
                .defaultHeader("X-API-Key", env.getRequiredProperty(p + "api-key"))
                .build();
    }
}
