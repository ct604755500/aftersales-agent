package com.aftersales.care.domain.shared;

import java.util.UUID;

/** 为新记录分配唯一编号，避免把不同请求的操作和费用记在一起。 */
public final class Identifiers {
    /** 各类业务记录都可以直接调用这里的静态方法生成编号。 */
    private Identifiers() {}

    /** 生成一个随机 UUID，用来区分不同的对话运行、后台任务或密钥记录。 */
    public static String id() {
        return UUID.randomUUID().toString();
    }
}
