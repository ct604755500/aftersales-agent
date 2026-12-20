package com.aftersales.care.workflow.definition;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 根据服务配置选择本地审核或企业审批流程。 */
@Component
public class WorkflowPolicy {
    private final boolean external;

    /** 根据部署配置决定使用本地审批还是企业审批。配置了地址并不能证明外部服务现在可用。 */
    public WorkflowPolicy(@Value("${care.workflow.url}") String url) {
        this.external = !url.isBlank();
    }

    /** 判断新申请是否应送到企业审批系统。外部系统出错时不能自动改为本地批准。 */
    public boolean external() {
        return external;
    }

    /** 分别查找投诉升级和普通售后审核应使用的企业流程编号。 */
    public String process(String kind) {
        return "投诉".equals(kind) ? "complaint_escalation" : "aftersales_review";
    }
}
