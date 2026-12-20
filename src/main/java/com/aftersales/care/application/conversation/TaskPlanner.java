package com.aftersales.care.application.conversation;

import com.aftersales.care.agent.intent.IntentAnalyzer;
import com.aftersales.care.application.aftersales.FulfilmentStore;
import com.aftersales.care.application.complaint.*;
import com.aftersales.care.application.complaint.ClaimView;
import com.aftersales.care.application.ontology.OntologyService;
import com.aftersales.care.domain.complaint.Claim;
import com.aftersales.care.domain.equipment.Equipment;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.ontology.mapping.BusinessGraph;
import com.aftersales.care.ontology.model.*;
import com.aftersales.care.ontology.model.BusinessTask;
import com.aftersales.care.ontology.model.IntentPlan;
import java.util.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 把一段话拆成能分别办理的任务。例如“催一下维修，再查退款”需要找到两张不同的申请。 */
@Service
@RequiredArgsConstructor
public class TaskPlanner {
    private final IntentAnalyzer analyzer;
    private final BusinessGraph graph;
    private final OntologyService ontology;
    private final ClaimRepository claims;
    private final FulfilmentStore store;

    /** 从用户的话中识别出的一项诉求，记录业务类型、用户想做的操作、原因和涉及的设备。 */
    private record Goal(String kind, String action, String reason, String device) {}

    /** 把客户的每项要求分别对应到设备和申请，记下明确禁止的操作。这里只列出待确认的任务，不执行办理。 */
    public IntentPlan plan(
            Actor actor,
            String text,
            List<Equipment> devices,
            String selected,
            List<Map<String, Object>> history) {
        OntologyService.Snapshot snapshot = ontology.current();
        IntentPlan base = analyzer.parse(text);
        LinkedHashSet<Goal> goals = new LinkedHashSet<Goal>();
        ArrayList<String> constraints = new ArrayList<String>();
        HashMap<String, Set<String>> denied = new HashMap<String, Set<String>>();
        if (text.matches("(?s).*(别|不要|不能|不许)(取消|撤销|撤回).*投诉.*"))
            constraints.add("COMPLAINT:CANCEL:DENY");
        if (text.matches("(?s).*(别|不要|不用)(派人|上门).*")) constraints.add("REPAIR:DISPATCH:DENY");
        for (String part : text.split("[。；，,！?？\\n]+")) {
            String device = resolve(part, devices, selected);
            IntentPlan one = analyzer.parse(part);
            for (String k : one.excluded())
                denied.computeIfAbsent(k, x -> new HashSet<>()).add(device);
            for (String k : one.drafts())
                if (!(k.equals("维修") && part.matches(".*(上周|上月|已经|之前|上次|昨天|前天|去年|刚刚).*申请.*")))
                    goals.add(new Goal(k, "CREATE", reason(text), device));
            if (part.matches(".*(怎么还没来|催办|催一下|没人联系|无人响应|还没联系).*"))
                goals.add(new Goal("维修", "REMIND", "SERVICE_DELAY", device));
            if (part.matches(".*(收费不合理|费用.*不同意|收了.*(钱|元|块)|账单.*不符).*"))
                goals.add(new Goal("费用复核", "CREATE", "FEE_DISPUTE", device));
            if (part.matches(".*(先撤销|先撤回|取消|撤销|撤回).*")
                    && !part.matches(".*(别|不要|不能|不许)(取消|撤销|撤回).*"))
                goals.add(new Goal(target(part), "CANCEL", "HISTORY", device));
            if (part.matches(".*(再来修|再修一次|安排个人|安排人过来).*")
                    && !constraints.contains("REPAIR:DISPATCH:DENY"))
                goals.add(new Goal("维修", "CREATE", reason(text), device));
            if (part.matches(".*(视频|补充材料|上传.*凭证).*"))
                goals.add(new Goal("补充", "SUPPLEMENT", "EVIDENCE", device));
            if (part.matches(".*(换成|改为|改约|远程沟通|更换联系人).*"))
                goals.add(
                        new Goal(
                                "变更", "AMEND", part.contains("远程") ? "REMOTE" : "CONTACT", device));
            if (part.matches(".*(领导|升级投诉|主管联系|投诉升级).*"))
                goals.add(new Goal("升级", "ESCALATE", "SERVICE_DELAY", device));
            if (part.matches(".*(新问题|新的问题).*"))
                goals.add(new Goal("维修", "CREATE", "NEW_ISSUE", device));
            if (part.matches(".*(原问题复发|原来的问题又出现).*"))
                goals.add(new Goal("维修", "REOPEN", "RECURRENCE", device));
            if (part.matches(".*(查一下|查询|进度|到账|状态|保修|保内|质保|什么时候).*")
                    && !part.matches(".*(不用|先别)上门.*"))
                goals.add(new Goal(target(part), "QUERY", "HISTORY", device));
        }
        // 例如“一号车间不要维修，三号车间申请维修”只排除一号。无法判断客户说的是哪台设备时，先不生成相关申请。
        goals.removeIf(
                g ->
                        g.action.equals("CREATE")
                                && denied.getOrDefault(g.kind, Set.of()).stream()
                                        .anyMatch(
                                                d ->
                                                        d.isBlank()
                                                                || g.device.isBlank()
                                                                || d.equals(g.device)));
        if (goals.stream().anyMatch(g -> g.action.equals("ESCALATE")))
            goals.removeIf(g -> g.kind.equals("投诉") && g.action.equals("CREATE"));
        if (goals.stream().anyMatch(g -> g.action.equals("REMIND")))
            goals.add(new Goal("维修", "QUERY", "SERVICE_DELAY", selected));
        if (goals.isEmpty()
                && !selected.isBlank()
                && !history.isEmpty()
                && text.matches(".*(那台|车间|这台).*")
                && Objects.toString(history.getFirst().get("device"), "").isBlank()) {
            String previous = history.getFirst().get("question").toString();
            if (previous.matches(".*(报修|安排个人|申请维修).*"))
                goals.add(new Goal("维修", "CREATE", reason(previous), selected));
        }
        if (goals.isEmpty()
                && base.intents().contains("维修")
                && text.contains("安排")
                && !constraints.contains("REPAIR:DISPATCH:DENY")
                && !denied.containsKey("维修"))
            goals.add(new Goal("维修", "CREATE", reason(text), selected));
        List<ClaimView> data = claims.list(actor);
        List<Equipment> filtered =
                devices.stream()
                        .filter(
                                d ->
                                        (!text.contains("折弯") || d.label().contains("折弯"))
                                                && (!text.contains("去年")
                                                        || d.purchased() != null
                                                                && d.purchased().getYear()
                                                                        == java.time.LocalDate.now(
                                                                                                java
                                                                                                        .time
                                                                                                        .ZoneId
                                                                                                        .of(
                                                                                                                "Asia/Shanghai"))
                                                                                        .getYear()
                                                                                - 1))
                        .toList();
        devices = filtered;
        ArrayList<BusinessTask> tasks = new ArrayList<BusinessTask>();
        TreeSet<String> intents = new TreeSet<>(base.intents());
        TreeSet<String> drafts = new TreeSet<String>();
        for (Goal g : goals) {
            intents.remove("待澄清");
            intents.add(g.kind);
            boolean conflict =
                    (g.kind.equals("退款") || g.kind.equals("换货"))
                            && g.action.equals("CREATE")
                            && goals.stream()
                                    .anyMatch(
                                            x ->
                                                    x.action.equals("CREATE")
                                                            && x.device.equals(g.device)
                                                            && !x.kind.equals(g.kind)
                                                            && Set.of("退款", "换货").contains(x.kind));
            if (conflict) intents.add("待澄清");
            BusinessTask task = resolveTask(g, data, devices, constraints, conflict, snapshot);
            tasks.add(task);
            if (task.action().equals("CREATE") && task.status().equals("待确认"))
                drafts.add(task.kind());
        }
        if (tasks.stream().map(BusinessTask::device).distinct().count() > 1
                || tasks.stream().anyMatch(t -> t.status().equals("待选设备"))) drafts.clear();
        if (tasks.stream().anyMatch(t -> t.status().equals("冲突"))) drafts.clear();
        return new IntentPlan(
                intents, base.excluded(), drafts, List.copyOf(tasks), snapshot.revision());
    }

    /** 只在用户能看到的设备中查找。一个分句同时匹配多台设备时，等待用户选定。 */
    private String resolve(String part, List<Equipment> devices, String selected) {
        List<Equipment> matches =
                devices.stream()
                        .filter(
                                d ->
                                        part.contains(d.id())
                                                || part.contains(d.site())
                                                || part.contains(d.saleNo()))
                        .toList();
        if (matches.size() == 1) return matches.getFirst().id();
        return matches.size() > 1 ? "" : selected;
    }

    /** 把客户叙述的原因记作待核实线索。例如客户说修过三次，实际次数要查维修记录。 */
    private String reason(String text) {
        if (text.matches("(?s).*(好几次|修了.*次|修过|反复|又出问题).*")) return "REPEATED_REPAIR";
        if (text.matches("(?s).*(停产|不能正常生产).*")) return "PRODUCTION_STOP";
        return text.matches("(?s).*(上周|一直|没人联系).*") ? "SERVICE_DELAY" : "CUSTOMER_REQUEST";
    }

    /** 判断客户想查询或撤回的是哪类事项，例如“撤回退款”只针对退款申请。 */
    private String target(String part) {
        if (part.matches(".*(退款|到账|退钱).*")) return "退款";
        if (part.contains("投诉")) return "投诉";
        if (part.contains("换货")) return "换货";
        if (part.matches(".*(保修|保内|质保).*")) return "保修";
        if (part.matches(".*(维修|报修).*")) return "维修";
        return "进度";
    }

    /** 找出与这项要求对应的原申请。无法唯一确定时请用户选择。已付款的退款不能直接撤回。 */
    private BusinessTask resolveTask(
            Goal goal,
            List<ClaimView> visible,
            List<Equipment> devices,
            List<String> constraints,
            boolean conflict,
            OntologyService.Snapshot snapshot) {
        BusinessGraph.Route route = graph.route(goal.kind);
        String kind =
                switch (goal.kind) {
                    case "升级" -> "投诉";
                    case "变更", "补充" -> "维修";
                    default -> goal.kind;
                };
        boolean creating = goal.action.equals("CREATE"), query = goal.action.equals("QUERY");
        List<ClaimView> rows =
                visible.stream()
                        .filter(
                                r ->
                                        (kind.equals("进度") || r.kind().equals(kind))
                                                && (goal.device.isBlank()
                                                        || goal.device.equals(r.device())))
                        .toList();
        List<ClaimView> active = rows.stream().filter(r -> !Claim.closed(r.state())).toList();
        List<ClaimView> candidates =
                query
                                || goal.action.equals("REOPEN")
                                || goal.action.equals("CANCEL") && active.isEmpty()
                        ? rows
                        : active;
        ClaimView target = candidates.size() == 1 ? candidates.getFirst() : null;
        boolean ambiguous = goal.device.isBlank() && creating;
        String device = goal.device;
        if (!creating && target != null) device = Objects.toString(target.device(), "");
        String status = "待确认", message = "", ref = target == null ? "" : target.id();
        if (conflict) {
            status = "冲突";
            message = "退款与换货只能选择一种，请确认处置方式。";
        } else if (ambiguous) {
            status = "待选设备";
            message =
                    devices.stream()
                            .map(
                                    d ->
                                            d.site()
                                                    + " "
                                                    + d.id()
                                                    + " "
                                                    + d.label()
                                                    + " "
                                                    + Objects.toString(d.purchased(), ""))
                            .collect(Collectors.joining("、"));
            if (message.isBlank()) message = "未匹配授权设备，请核实购买日期、型号或销售订单。";
        } else if (creating) {
            if (!active.isEmpty() && !device.isBlank()) {
                status = "已有在途";
                message = "请补充原单或催办，避免重复受理。";
            } else {
                message =
                        kind.equals("投诉")
                                ? "可以先提交投诉，原维修单号和承诺联系时间不是提交条件。判断是否超时需另行核对受理记录和适用时限。"
                                : "核对资料后提交。";
                ref = "";
            }
        } else if (query) {
            status = "已查询";
            message =
                    kind.equals("保修")
                            ? "请对照订单和保修期限。"
                            : rows.stream()
                                    .limit(5)
                                    .map(
                                            c ->
                                                    c.id()
                                                            + " "
                                                            + c.state()
                                                            + (c.dueAt() != null
                                                                            && c.dueAt()
                                                                                    < System
                                                                                            .currentTimeMillis()
                                                                    ? " 已超期"
                                                                    : ""))
                                    .collect(Collectors.joining("、"));
            if (message.isEmpty()) message = "未查到授权范围内的记录。";
        } else if (target == null) {
            status = "待选事项";
            message = "请在售后服务中核对原申请。";
        } else if (!snapshot.permits(target.state(), goal.action)) {
            status = "不可执行";
            message = "当前为" + target.state() + "，不能直接变更，请联系专员。";
        } else {
            message = target.state() + " · 请打开事项核对后办理。";
        }
        return new BusinessTask(
                goal.kind,
                route.object(),
                goal.action,
                goal.reason,
                device,
                ref,
                device.isEmpty() ? "HISTORY_REQUIRED" : "RESOLVED",
                List.copyOf(constraints),
                route.facts(),
                route.skill(),
                route.tool(),
                route.workflow(),
                !query,
                status,
                message);
    }

    /** 查询当前用户有权查看的设备资料，按任务需要整理维修、收费和退款情况，不把联系人和财务流水号交给模型。 */
    public String evidence(Actor actor, String device, IntentPlan plan) {
        if (device.isBlank() || plan.tasks().isEmpty()) return "";
        Set<String> required =
                plan.tasks().stream()
                        .flatMap(t -> t.requiredFacts().stream())
                        .collect(Collectors.toSet());
        Map<String, Object> info = store.dossier(actor, device);
        StringBuilder out = new StringBuilder();
        List<?> records = (List<?>) info.get("repairs");
        if (required.contains("REPAIR_HISTORY"))
            out.append("\n已完工维修 ")
                    .append(
                            records.stream()
                                    .filter(r -> "已完工".equals(((Map<?, ?>) r).get("stage")))
                                    .count())
                    .append(" 次");
        if (required.contains("QUOTE")) {
            for (Object row : records) {
                Map<?, ?> job = (Map<?, ?>) row;
                if (job.get("fee") != null)
                    out.append("\n维修记录 ")
                            .append(job.get("id"))
                            .append(" 费用 ")
                            .append(job.get("fee"))
                            .append(" 元，报价确认 ")
                            .append(Objects.toString(job.get("quote_confirmed"), "待核实"));
            }
        }
        if (required.contains("REFUND_HISTORY")) {
            for (Object row : (List<?>) info.get("refunds")) {
                Map<?, ?> item = (Map<?, ?>) row;
                out.append("\n退款 ")
                        .append(item.get("id"))
                        .append(" ")
                        .append(item.get("state"))
                        .append("，已核到账 ")
                        .append(Objects.toString(item.get("amount"), "未登记"));
            }
        }
        if (required.contains("COMPLAINT_HISTORY"))
            out.append("，历史投诉 ").append(((List<?>) info.get("complaints")).size()).append(" 项");
        if (required.contains("SALES_ORDER") || required.contains("CONTRACT"))
            for (Object row : (List<?>) info.get("sale")) {
                Map<?, ?> sale = (Map<?, ?>) row;
                out.append("\n合同 ")
                        .append(sale.get("contract_no"))
                        .append("，验收 ")
                        .append(sale.get("accepted"))
                        .append("。")
                        .append(sale.get("terms"));
            }
        return out.toString();
    }
}
