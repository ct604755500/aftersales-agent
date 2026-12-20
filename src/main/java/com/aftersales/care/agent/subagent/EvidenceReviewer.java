package com.aftersales.care.agent.subagent;

import com.aftersales.care.agent.prompt.AgentPrompts;
import io.agentscope.harness.agent.subagent.SubagentDeclaration;
import io.agentscope.harness.agent.subagent.WorkspaceMode;
import java.io.IOException;
import java.util.List;

/** 为主助手提供一个复核退款材料的子助手。它可以指出缺少的证据，没有审批权。 */
public final class EvidenceReviewer {
    /** 每次需要复核时都单独创建配置，避免不同用户共用同一个复核助手。 */
    private EvidenceReviewer() {}

    /**
     * 准备一个只负责核对证据的子助手。它不能调用工具，最多运行两轮，是否请它复核由主助手决定。
     *
     * @param revision 售后主助手的版本号。旧会话继续使用与原主助手配套的复核指令
     * @throws IOException 无法读取应用自带的复核说明
     */
    public static SubagentDeclaration definition(int revision) throws IOException {
        String path = revision == 1 ? "care/history/v1/reviewer.md" : "care/reviewer.md";
        return SubagentDeclaration.builder()
                .name("reviewer")
                .description("复核退款证据缺口")
                .inlineAgentsBody(AgentPrompts.resource(path))
                .workspaceMode(WorkspaceMode.ISOLATED)
                .inheritParentPermissions(true)
                .tools(List.of())
                .maxIters(2)
                .build();
    }
}
