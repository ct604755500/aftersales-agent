package com.aftersales.care.domain.shared;

/** 各项业务共用的条件检查，失败时返回调用方给出的业务提示。 */
public final class BusinessRules {
    /** 各项业务直接调用这里的静态检查方法，无需保存校验状态。 */
    private BusinessRules() {}

    /** 条件不满足时立即停止当前操作，把失败原因交给统一的异常处理器返回给用户。 */
    public static void check(boolean ok, String msg) {
        if (!ok) throw new IllegalArgumentException(msg);
    }
}
