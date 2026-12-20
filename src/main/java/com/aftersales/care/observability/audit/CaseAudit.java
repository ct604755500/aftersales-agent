package com.aftersales.care.observability.audit;

/** 把申请变更和操作记录一起保存，方便根据请求追踪号查清谁在什么时候做了什么。 */
public interface CaseAudit {
    /** 在这项申请的时间线上记录操作人、操作内容和办理说明。 */
    void event(String cid, String action, String actor, String note);
}
