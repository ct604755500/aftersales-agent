package com.aftersales.care.domain.identity;

import static com.aftersales.care.domain.shared.BusinessRules.check;

/** 用户登录后由服务端确定的身份。查数据时按所属企业限制范围，办理申请时再按岗位检查权限。 */
public record Actor(String name, String company, String role) {
    /** 判断当前账号是否属于内部人员。能查看内部资料不代表能审批所有申请。 */
    public boolean staff() {
        return java.util.Set.of("staff", "admin", "technical", "commercial", "finance")
                .contains(role);
    }

    /** 仅允许内部人员继续操作，客户和无法识别的角色会被拒绝。 */
    public void requireStaff() {
        check(staff(), "仅允许内部人员");
    }

    /** 要求当前用户具有主管权限，适用于调整服务时限、提交助手审核和恢复失败任务等操作。 */
    public void requireAdmin() {
        check(role.equals("admin"), "仅管理员可操作");
    }
}
