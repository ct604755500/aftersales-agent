package com.aftersales.care.application.model;

import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** 读取系统模型的价格和费用归属。个人模型使用创建该模型配置时填写的价格。 */
@Component
@RequiredArgsConstructor
public class CostSettings {
    private final Environment env;

    /** 读取每百万 Token 的输入或输出单价。没有配置价格时无法估价，不能按免费计算。 */
    public BigDecimal price(String direction) {
        BigDecimal value = env.getProperty("care.billing.system-" + direction, BigDecimal.class);
        if (value != null
                && (value.signum() < 0
                        || value.scale() > 6
                        || value.precision() - value.scale() > 9))
            throw new IllegalArgumentException("系统模型单价无效");
        return value;
    }

    /** 从服务端配置查找调用人所属部门，用户不能在提问时指定其他部门承担费用。 */
    public String department(String owner) {
        return env.getProperty("care.billing.departments." + owner, "未分配");
    }

    /** 读取本次调用的系统模型名称。日后切换模型，历史账单仍显示当时的名称。 */
    public String model() {
        return env.getProperty("app.agent.model-name", "system");
    }
}
