package com.aftersales.care.memory.compaction;

import io.agentscope.harness.agent.memory.compaction.CompactionConfig;

/** 对话太长时，可以缩短本轮提供给模型的内容。数据库里的对话原文仍然保留，摘要不能作为授权或付款凭证。 */
public final class CompactionPolicy {
    /** 每次调用都生成一份独立的压缩配置，避免不同会话互相影响。 */
    private CompactionPolicy() {}

    /** 本轮内容达到 12000 个 Token 时开始压缩，保留最近四条消息。压缩前不额外写入长期记忆。 */
    public static CompactionConfig standard() {
        return CompactionConfig.builder()
                .triggerTokens(12000)
                .keepMessages(4)
                .flushBeforeCompact(false)
                .offloadBeforeCompact(false)
                .build();
    }
}
