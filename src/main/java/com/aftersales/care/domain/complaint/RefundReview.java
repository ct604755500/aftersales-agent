package com.aftersales.care.domain.complaint;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.domain.identity.Actor;
import java.util.List;

/** 本地退款依次由售后、技术、商务和财务审核。使用外部审批时，审批顺序由外部系统管理。 */
public final class RefundReview {
    private static final List<String> STAGES = List.of("售后", "技术", "商务", "财务");
    private static final List<String> ROLES =
            List.of("admin", "technical", "commercial", "finance");

    /** 审批顺序由系统统一规定，页面不能自行跳过某一级。 */
    private RefundReview() {}

    /** 根据已有的审批意见数确定轮到哪个岗位。例如第一条意见提交后，就轮到技术岗。 */
    public static String stage(int index) {
        check(index >= 0 && index < STAGES.size(), "审核已完成");
        return STAGES.get(index);
    }

    /** 核对当前审批岗位并禁止本人审批自己送审的申请。财务批准后，还要单独核对是否到账。 */
    public static ClaimTransition review(
            Actor actor, String requester, int index, boolean pass, long due) {
        String stage = stage(index);
        check(ROLES.get(index).equals(actor.role()), "当前需" + stage + "审核");
        check(requester != null && !requester.equals(actor.name()), "不可自审");
        if (!pass) return new ClaimTransition("已拒绝", stage, null);
        return index == 3
                ? new ClaimTransition("待付款核对", "财务", due)
                : new ClaimTransition("待审批", stage(index + 1) + "审核", due);
    }
}
