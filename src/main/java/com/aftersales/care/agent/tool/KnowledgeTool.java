package com.aftersales.care.agent.tool;

import io.agentscope.core.tool.Tool;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;

/** 让助手查看本次问题已经检索到的参考资料，不提供任意搜索入口。 */
@RequiredArgsConstructor
public final class KnowledgeTool {
    private final String evidence;
    private final Consumer<String> listener;

    /** 返回本次提问已经查到的知识片段。模型不能通过这个工具切换知识库或访问其他网站。 */
    @Tool(name = "knowledge_lookup", description = "查看企业知识库本次检索片段与来源编号", readOnly = true)
    public String lookup() {
        listener.accept("knowledge_lookup");
        return evidence;
    }
}
