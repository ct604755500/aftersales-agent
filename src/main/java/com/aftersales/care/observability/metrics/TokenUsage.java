package com.aftersales.care.observability.metrics;

import java.math.BigDecimal;

/**
 * 供应商报告的一次模型调用用量，单位都是 Token。
 *
 * @param inputTokens 发给模型的内容用量
 * @param outputTokens 模型生成的内容用量
 * @param cachedTokens 命中缓存的用量，只做分析，不再加到输入量里
 * @param reasoningTokens 模型推理过程的用量，只做分析，不再加到输出量里
 */
public record TokenUsage(int inputTokens, int outputTokens, int cachedTokens, int reasoningTokens) {
    /** 按每百万输入和输出 Token 的单价估算本次费用。缓存和推理用量不重复计费。缺少单价时返回空值。 */
    public BigDecimal estimate(BigDecimal in, BigDecimal out) {
        if (in == null || out == null) return null;
        return in.multiply(BigDecimal.valueOf(inputTokens))
                .add(out.multiply(BigDecimal.valueOf(outputTokens)))
                .movePointLeft(6);
    }
}
