package com.aftersales.care.workflow.integration;

/** 通过统一接口向企业系统发起审批或查询结果，无需直接访问对方的数据库和登录会话。 */
public interface ApprovalGateway {
    /** 审批系统返回的结果。用本地任务编号找到对应申请，用外部流程编号继续查询审批进度。 */
    record Result(String businessKey, String instanceId, String status) {}

    /**
     * 用同一业务编号查找审批。只要曾取得流程编号，即使暂时查不到，也不能再创建一条。
     *
     * @param key 本地任务编号，重试时保持不变
     * @param cid 需要审批的售后申请编号
     * @param task 对应的企业审批流程类型
     * @param started 以前是否已经取得外部流程编号
     * @return 本次查询对应的业务编号、外部流程编号和审批状态
     * @throws Exception 无法确认审批结果时，交给调度器稍后重新查询
     */
    Result sync(String key, String cid, String task, boolean started) throws Exception;
}
