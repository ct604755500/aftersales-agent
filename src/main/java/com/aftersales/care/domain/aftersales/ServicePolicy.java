package com.aftersales.care.domain.aftersales;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 检查同一张服务单上的多个要求能否一起办理。例如同一件商品不能同时退款和换货。 */
public final class ServicePolicy {
    /** 这组规则只检查传入的申请类型，直接调用静态方法即可。 */
    private ServicePolicy() {}

    public static final Set<String> KINDS = Set.of("维修", "退款", "换货", "投诉", "费用复核");

    /** 检查是否选择了有效且不重复的申请类型。即使直接调用接口，也不能把退款和换货一起提交。 */
    public static void validate(List<String> kinds) {
        check(
                !kinds.isEmpty()
                        && KINDS.containsAll(kinds)
                        && new HashSet<>(kinds).size() == kinds.size(),
                "请检查申请类型");
        check(!(kinds.contains("退款") && kinds.contains("换货")), "请明确选择退款或换货");
    }

    /** 为新申请选择负责部门。退款和费用复核先交商务组，其余交售后组。 */
    public static String department(String kind) {
        return Set.of("退款", "费用复核").contains(kind) ? "商务组" : "售后组";
    }
}
