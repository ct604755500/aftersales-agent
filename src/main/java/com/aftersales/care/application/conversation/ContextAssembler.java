package com.aftersales.care.application.conversation;

import com.aftersales.care.agent.context.ServiceContext;
import com.aftersales.care.application.complaint.ClaimRepository;
import com.aftersales.care.application.equipment.EquipmentService;
import com.aftersales.care.application.quality.PortfolioService;
import com.aftersales.care.domain.contract.Warranty;
import com.aftersales.care.domain.equipment.Equipment;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.ontology.model.IntentPlan;
import java.util.*;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 弄清客户问的是哪台设备，再准备订单、历史记录和回答所需的资料。 */
@Service
@RequiredArgsConstructor
public class ContextAssembler {
    private final EquipmentService equipment;
    private final ClaimRepository claims;
    private final PortfolioService portfolio;
    private final TaskPlanner planner;

    /** 先看客户在问题里点名的设备，再看页面选择，最后才用上轮对话理解“那台机器”。涉及多台设备时分别列出任务，避免误合成一张申请。 */
    public ServiceContext assemble(
            Actor actor, String code, ChatRequest ask, List<Map<String, Object>> history) {
        if (!code.equals("care")) {
            String content = code.equals("insights") ? portfolio.summary(actor) : "";
            return new ServiceContext("", content, content, ChatResult.EMPTY_PLAN);
        }
        String device = Objects.toString(ask.device(), "");
        if (device.isBlank()
                && !history.isEmpty()
                && ask.content().matches(".*(上次|这台|刚才|那台|之前|昨天).*"))
            device = Objects.toString(history.getFirst().get("device"), "");
        List<Equipment> devices = equipment.devices(actor);
        List<Equipment> mentioned =
                devices.stream()
                        .filter(
                                d ->
                                        ask.content().contains(d.id())
                                                || ask.content().contains(d.site())
                                                || ask.content().contains(d.saleNo()))
                        .toList();
        String selected =
                mentioned.size() > 1
                        ? ""
                        : mentioned.size() == 1 ? mentioned.getFirst().id() : device;
        IntentPlan plan = planner.plan(actor, ask.content(), devices, selected, history);
        String summary =
                plan.tasks().stream()
                        .map(
                                t ->
                                        t.device()
                                                + " "
                                                + t.kind()
                                                + " · "
                                                + t.status()
                                                + " "
                                                + t.result())
                        .collect(Collectors.joining("\n"));
        if (selected.isBlank()) {
            String answer = summary.isBlank() ? "请提供服务单号或选择设备。暂缺订单时可以先提交问题。" : summary;
            return new ServiceContext("", answer, answer, plan);
        }
        Equipment item =
                devices.stream()
                        .filter(d -> selected.equals(d.id()))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("未找到授权设备"));
        String records = String.join("\n", claims.snapshot(actor, selected));
        String facts =
                selected
                        + " · "
                        + item.label()
                        + " · "
                        + item.site()
                        + "\n"
                        + new Warranty(item.saleNo(), item.warrantyUntil()).description()
                        + "\n"
                        + (records.isBlank() ? "暂无相关申请" : records)
                        + planner.evidence(actor, selected, plan);
        return new ServiceContext(selected, facts, facts + "\n" + summary, plan);
    }
}
