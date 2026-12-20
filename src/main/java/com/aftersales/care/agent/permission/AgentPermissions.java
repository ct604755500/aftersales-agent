package com.aftersales.care.agent.permission;

import io.agentscope.core.permission.PermissionBehavior;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionMode;
import io.agentscope.core.permission.PermissionRule;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.skill.runtime.SkillLoadTool;
import io.agentscope.harness.agent.tools.ToolsConfig;
import java.util.ArrayList;

/** 限定助手可以使用的工具。工具必须已经注册，并且通过 SDK 的权限检查。 */
public final class AgentPermissions {
    /** 权限设置只需调用静态方法，无需创建实例。 */
    private AgentPermissions() {}

    /** 仅开放本轮注册的工具和技能加载功能。只有售后助手可以把复核工作交给预先定义的子助手。 */
    public static void configure(HarnessAgent.Builder builder, Toolkit toolkit, boolean care) {
        ArrayList<String> allowed = new ArrayList<>(toolkit.getToolNames());
        allowed.add(SkillLoadTool.TOOL_NAME);
        if (care) allowed.add("agent_spawn");
        ToolsConfig tools = new ToolsConfig();
        tools.setAllow(allowed);
        tools.setStrictAllow(true);
        tools.setDefaultToolsEnabled(false);
        PermissionContextState.Builder permission =
                PermissionContextState.builder().mode(PermissionMode.DONT_ASK);
        for (String name : allowed)
            permission.addAllowRule(
                    name, new PermissionRule(name, null, PermissionBehavior.ALLOW, "care"));
        builder.toolsConfig(tools).permissionContext(permission.build());
    }
}
