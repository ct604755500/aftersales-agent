package com.aftersales.care.domain.maintenance;

import static com.aftersales.care.domain.shared.BusinessRules.check;

/** 办理人员填写的派工说明，包括安排哪位工程师、约在什么时间服务。 */
public record Dispatch(String assignment) {
    /** 检查派工说明是否填写、长度能否保存。工程师和预约时间由办理人填写。 */
    public Dispatch {
        check(
                assignment != null && !assignment.isBlank() && assignment.length() <= 64,
                "填写工程师及预约时间，限64字");
    }
}
