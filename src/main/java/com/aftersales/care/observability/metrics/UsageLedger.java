package com.aftersales.care.observability.metrics;

import com.aftersales.care.domain.identity.Actor;
import java.math.BigDecimal;
import java.util.Map;

/** 按实际发出的模型请求记录用量和费用，为个人额度检查和财务对账提供依据。 */
public interface UsageLedger {
    /** 查询当前账号的调用明细、费用、模型额度以及按助手和会话汇总的用量。 */
    Map<String, Object> usage(Actor actor);

    /** 统计平台承担的用户与部门费用，并按助手版本比较评测成绩和每道题的平均估价。 */
    Map<String, Object> overview();

    /** 列出等待财务核对的平台调用，不包含用户用个人密钥支付的费用。 */
    java.util.List<Map<String, Object>> pending();

    /** 只为已结束且尚未结算的平台调用登记一次实际费用。 */
    boolean settle(String request, BigDecimal amount, String reference, String reviewer);

    /** 查询这个模型配置累计用掉多少 Token，供下一次调用前检查是否超出额度。 */
    long consumed(String profile);

    /** 每次实际向模型发起请求时单独记一笔，关联本轮对话和当时使用的计价配置。 */
    void begin(String request, String run, String owner, String profile, String ref, long start);

    /** 记录本次调用的结果和供应商报告的用量。缺少用量或价格时，费用保持未知。 */
    void finish(String request, String status, TokenUsage u, BigDecimal cost, long start);

    /** 服务重启后，将上次未完成的调用标为未知。是否实际扣费需要另外核对。 */
    void recover();
}
