package com.aftersales.care.application.model;

import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** 从部署配置中读取可选供应商，并判断系统模型是否已配置密钥。 */
@Component
@RequiredArgsConstructor
public class ModelSettings {
    private final Environment env;

    /** 读取允许使用的供应商地址。保存模型时和实际调用前都要检查。 */
    public Set<String> hosts() {
        return Set.of(env.getRequiredProperty("care.allowed-hosts").split(","));
    }

    /** 配置了系统密钥才向页面提供系统模型名称，否则返回空字符串。 */
    public String systemModel() {
        return env.getProperty("app.agent.api-key", "").isBlank()
                ? ""
                : env.getProperty("app.agent.model-name", "");
    }
}
