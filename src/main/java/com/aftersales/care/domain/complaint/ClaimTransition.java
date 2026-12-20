package com.aftersales.care.domain.complaint;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.domain.maintenance.Dispatch;
import java.util.Set;

/**
 * 本次操作通过检查后准备保存的结果。计算结果本身不会修改数据库。
 *
 * @param state 操作后申请所处的阶段
 * @param owner 接下来由谁负责
 * @param due 下一次办理截止时间，无需计时时为空
 */
public record ClaimTransition(String state, String owner, Long due) {
    /**
     * 根据申请的当前状态和操作人权限，判断这一步能否执行以及下一步交给谁。这里不修改数据库。
     *
     * @param current 办理前的申请
     * @param a 实际操作人
     * @param op 本次操作，例如受理、派工或撤回
     * @param note 操作人填写的办理说明
     * @param facts 锁定申请后查到的送审人、最近的催办情况和同类申请等信息
     * @return 本次操作成功后应保存的状态、负责人和截止时间
     * @throws IllegalArgumentException 当前用户无权操作，或申请尚不满足办理条件
     */
    public static ClaimTransition decide(
            Claim current, Actor a, String op, String note, TransitionFacts facts) {
        String state = current.state(),
                kind = current.kind(),
                next = state,
                owner = current.assignee();
        Long due = current.dueAt();
        boolean refund = kind.equals("退款");
        if (!Set.of("补充", "撤回", "催办", "升级", "确认", "重开", "变更安排").contains(op)) a.requireStaff();
        check(!Claim.closed(state) || op.equals("回访") || op.equals("重开"), "申请已结束");
        switch (op) {
            case "暂停计时", "恢复计时" -> {
                a.requireAdmin();
                check(Set.of("待受理", "处理中").contains(state), "当前节点不能暂停或恢复");
            }
            case "联系客户" -> check(state.equals("处理中"), "请受理后登记联系");
            case "变更安排" ->
                    check(Set.of("待受理", "处理中").contains(state) && kind.equals("维修"), "当前不能变更维修安排");
            case "补充" -> {
                /* 补充说明不会改变办理进度，也不会重新计算截止时间。 */
            }
            case "催办" -> {
                check(!facts.recentReminder(), "一小时内已催办");
            }
            case "撤回" -> {
                check(Set.of("待受理", "处理中").contains(state), "已进入执行或审批阶段，请联系专员");
                next = "已撤回";
            }
            case "受理" -> {
                check(state.equals("待受理"), "已受理");
                next = "处理中";
                owner = a.name();
                due = facts.deadline();
            }
            case "升级", "送审" -> {
                check(
                        (op.equals("升级")
                                        && kind.equals("投诉")
                                        && Set.of("待受理", "处理中").contains(state))
                                || (op.equals("送审")
                                        && state.equals("处理中")
                                        && Set.of("退款", "换货", "费用复核").contains(kind)),
                        "当前不能审批");
                next = facts.externalApproval() ? "外部审批中" : "待审批";
                owner = "主管";
                due = facts.deadline();
            }
            case "批准", "拒绝" -> {
                check(!refund, "退款须逐级复核");
                a.requireAdmin();
                check(state.equals("待审批"), "请核对审批阶段");
                check(facts.requester() != null && !facts.requester().isBlank(), "缺少送审记录，需核查");
                check(!a.name().equals(facts.requester()), "不可自审");
                next = op.equals("拒绝") ? "已拒绝" : Claim.approved(kind);
                due = facts.deadline();
            }
            case "派工" -> {
                check(state.equals("处理中") && kind.equals("维修"), "仅处理中的维修可派工");

                owner = new Dispatch(note).assignment();
                due = facts.deadline();
            }
            case "办结" -> {
                check(
                        state.equals("处理中") && Set.of("维修", "投诉").contains(kind)
                                || state.equals("待执行"),
                        "请先完成受理或审批");
                next = "待确认";
                due = null;
            }
            case "登记到账" -> {
                check("finance".equals(a.role()), "需财务核实实际到账");
                check(state.equals("待付款核对") && refund, "请先批准退款");
                next = "待确认";
                due = null;
            }
            case "确认" -> {
                check(!a.staff() && state.equals("待确认"), "需客户确认");
                next = "已完成";
            }
            case "回访" -> {
                check(state.equals("已完成"), "请先完成服务");
            }
            case "重开" -> {
                check(
                        Set.of("待确认", "已完成").contains(state) && Set.of("维修", "投诉").contains(kind),
                        "当前不可重开");
                check(!facts.openSibling(), "已有新申请");
                next = "待受理";
                owner = "售后组";
                due = facts.deadline();
            }
            default -> throw new IllegalArgumentException("未知操作");
        }
        return new ClaimTransition(next, owner, Claim.closed(next) ? null : due);
    }
}
