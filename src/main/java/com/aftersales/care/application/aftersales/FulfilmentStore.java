package com.aftersales.care.application.aftersales;

import com.aftersales.care.application.complaint.ClaimAction;
import com.aftersales.care.domain.complaint.Claim;
import com.aftersales.care.domain.identity.Actor;
import java.math.BigDecimal;
import java.util.*;

/** 负责查询合同和服务历史，并记录提单之后的派工、维修、投诉、退款和回访情况。 */
public interface FulfilmentStore {
    /** 查询用户有权查看的订单、交付情况和历次售后记录。 */
    Map<String, Object> dossier(Actor actor, String device);

    /** 列出这张单可选的联系人和处理记录。调用前要先检查用户能否查看这项申请。 */
    Map<String, Object> detail(String claim);

    /** 查找这张服务单对应的合同，读取约定的响应时限。 */
    java.util.Optional<Integer> responseHours(String caseId);

    /** 保存整张服务单共用的上门地点、期望时间和生产受影响程度。 */
    void profile(String number, OpenCase order);

    /** 根据诉求种类创建维修工单、投诉记录或退换申请。 */
    void create(String cid, String kind, String company, String category, long now);

    /** 检查新联系人是否得到客户授权，再变更服务安排。同单其他申请需要刷新后才能继续办理。 */
    void amend(Claim claim, ClaimAction action);

    /** 核对设备是否已验收、还可以退多少钱，再保存本次申请的退款金额。 */
    void requestAmount(String cid, BigDecimal amount);

    /** 记录这一级审批由谁处理、是否通过以及审批意见。 */
    void decide(String cid, String stage, Actor actor, ClaimAction action, long now);

    /** 把处理结果和站内通知一起保存。申请更新失败时，两者都不生效。 */
    void record(Claim claim, Actor actor, ClaimAction action, long now);
}
