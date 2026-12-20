package com.aftersales.care.agent.tool;

import io.agentscope.core.tool.Tool;
import java.util.function.Consumer;

/** 让运营助手读取事先统计好的售后数据，避免把客户原话发给模型。 */
public final class PortfolioTool {
    private final String facts;
    private final Consumer<String> listener;

    /** 提供事先按权限汇总好的运营数据。模型不能更改统计范围。 */
    public PortfolioTool(String facts, Consumer<String> listener) {
        this.facts = facts;
        this.listener = listener;
    }

    /** 记录工具调用并返回统计结果，不向模型提供客户的原始对话。 */
    @Tool(name = "portfolio_counts", description = "只读统计当前可见的售后事项", readOnly = true)
    public String report() {
        listener.accept("portfolio_counts");
        return facts;
    }
}
