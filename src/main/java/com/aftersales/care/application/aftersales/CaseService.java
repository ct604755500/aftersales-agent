package com.aftersales.care.application.aftersales;

import static com.aftersales.care.domain.shared.BusinessRules.check;
import static com.aftersales.care.domain.shared.Identifiers.id;

import com.aftersales.care.application.equipment.EquipmentRepository;
import com.aftersales.care.domain.aftersales.ResponsePolicy;
import com.aftersales.care.domain.aftersales.ServicePolicy;
import com.aftersales.care.domain.complaint.Claim;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.observability.audit.CaseAudit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 负责首次提单。客户一次提出多个要求时，先核对设备和已有申请，再一次性保存整张单。 */
@Service
@RequiredArgsConstructor
public class CaseService {
    private final CaseRepository repository;
    private final FulfilmentStore fulfilment;
    private final EquipmentRepository equipment;
    private final ServiceEvidenceRepository evidence;
    private final CaseAudit audit;
    private final ServiceDeadlines deadlines;

    /**
     * 为客户提交的各项诉求创建同一张服务单。暂时没有设备编号时，按登录用户所属企业受理。 网络中断后重试，内容和请求号都没变就返回原单。只要一项申请与未办完的业务冲突，整张新单都不保存。
     */
    @Transactional
    public String open(Actor actor, OpenCase order) {
        check(
                !java.util.Set.of("technical", "commercial", "finance").contains(actor.role()),
                "审核岗位不能代客建单");
        ServicePolicy.validate(order.kinds());
        // 先锁定设备再查重复申请，防止两个人同时为同一设备创建相同的申请。
        String company = actor.company();
        if (!order.device().isBlank()) {
            company =
                    equipment
                            .lockCompany(actor, order.device())
                            .orElseThrow(() -> new IllegalArgumentException("设备不存在或无权访问"));
        } else check(!actor.staff(), "客服代办需先核对客户订单");
        // 客服可能已经补过订单。判断是不是重试时，要和客户第一次提交的内容比较。
        Optional<String> previous = repository.replay(actor, order);
        if (previous.isPresent()) return previous.get();
        // 客户从旧单发起投诉或复核时，要重新检查两张单是否属于同一企业、同一设备。
        if (order.sourceClaim() != null)
            check(evidence.linkable(order.sourceClaim(), company, order.device()), "关联事项与企业或订单不匹配");

        long now = System.currentTimeMillis();
        String number = "AS-" + id().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
        repository.insert(number, order, actor, now, company);
        fulfilment.profile(number, order);
        ResponsePolicy policy = deadlines.current();
        long deadline =
                policy.deadline(
                        now, fulfilment.responseHours(number).orElse(policy.defaultHours()));
        for (String kind : order.kinds()) {
            List<String> history = repository.previous(order.device(), kind);
            check(history.stream().allMatch(Claim::closed), "该设备已有相关在途申请，请补充原单或先撤回");
            String cid = number + "-" + kind;
            String owner = ServicePolicy.department(kind);
            if (history.contains("已完成") && kind.equals("维修")) owner = "售后主管";
            repository.insertClaim(cid, number, kind, owner, now, deadline);
            deadlines.start(cid, now, policy);
            String category =
                    order.summary().matches("(?s).*(收费|费用|报价|账单).*")
                            ? "费用争议"
                            : order.summary().matches("(?s).*(质量|故障|停机).*") ? "产品质量" : "售后服务";
            fulfilment.create(cid, kind, company, category, now);
            if (order.sourceClaim() != null)
                audit.event(order.sourceClaim(), "关联受理", actor.name(), "关联单号 " + number);
            audit.event(
                    cid,
                    "提交",
                    actor.name(),
                    order.device().isBlank()
                            ? "待客服补核订单或设备线索"
                            : history.contains("已完成") ? "存在历史同类服务，请核对是否复发" : "已分配至" + owner);
        }
        return number;
    }
}
