package com.aftersales.care.agent.tool;

import io.agentscope.core.tool.Tool;
import java.util.function.Consumer;

/** 让售后助手读取本轮已核实的订单和服务记录。模型不能指定另一个客户或设备。 */
public final class ServiceSnapshotTool {
    private final String facts;
    private final Consumer<String> listener;

    /** 保存当前用户有权查看的售后资料。模型不能自行换一个设备编号来查其他设备。 */
    public ServiceSnapshotTool(String facts, Consumer<String> listener) {
        this.facts = facts;
        this.listener = listener;
    }

    /** 记录本次查询并返回已准备好的资料。重复调用时不会重新查库。 */
    @Tool(name = "service_snapshot", description = "读取本轮用户已授权的设备及服务状态", readOnly = true)
    public String lookup() {
        listener.accept("service_snapshot");
        return facts;
    }
}
