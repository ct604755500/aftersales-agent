package com.aftersales.care.domain.complaint;

import java.util.Set;

/**
 * 办理前读取的申请状态。一张服务单上的每项申请都有自己的负责人、版本和截止时间。
 *
 * @param id 当前申请编号
 * @param caseId 所属服务单号
 * @param kind 诉求类型，例如维修或退款
 * @param state 当前办理阶段
 * @param assignee 当前负责人或负责部门
 * @param revision 每次修改后递增的版本号，防止旧页面覆盖新进度
 * @param dueAt 当前步骤的截止时间，单位为毫秒时间戳。没有期限或暂停计时时为空
 */
public record Claim(
        String id,
        String caseId,
        String kind,
        String state,
        String assignee,
        int revision,
        Long dueAt) {
    /** 已完成、已撤回或已拒绝的申请不再阻止客户提交同类申请。 */
    public static boolean closed(String state) {
        return Set.of("已完成", "已撤回", "已拒绝").contains(state);
    }

    /** 决定批准后该做什么。退款要等财务核对到账，投诉继续处理，其他业务等待执行。 */
    public static String approved(String kind) {
        return switch (kind) {
            case "退款" -> "待付款核对";
            case "投诉" -> "处理中";
            default -> "待执行";
        };
    }
}
