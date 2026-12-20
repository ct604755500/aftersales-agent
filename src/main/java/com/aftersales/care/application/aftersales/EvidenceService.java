package com.aftersales.care.application.aftersales;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.application.complaint.ClaimRepository;
import com.aftersales.care.application.equipment.EquipmentRepository;
import com.aftersales.care.domain.complaint.Claim;
import com.aftersales.care.domain.contract.DocumentPolicy;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.observability.audit.CaseAudit;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 负责补订单、检查缺少的材料和上传下载附件。读取或修改材料前先检查申请归属。 */
@Service
@RequiredArgsConstructor
public class EvidenceService {
    private final ServiceEvidenceRepository evidence;
    private final FulfilmentStore fulfilment;
    private final EquipmentRepository equipment;
    private final CaseRepository cases;
    private final ClaimRepository claims;
    private final CaseAudit audit;

    /** 先确认用户能查看这项申请，再按附件类型列出缺少的材料。材料是否真实仍需人工核实。 */
    public Map<String, Object> preflight(Actor actor, String cid) {
        Map<String, Object> facts =
                evidence.details(actor, cid)
                        .orElseThrow(() -> new IllegalArgumentException("找不到申请"));
        List<Map<String, Object>> files = evidence.documents(cid);
        List<String> missing =
                DocumentPolicy.missing(
                        facts.get("kind").toString(),
                        facts.get("sale_no") != null,
                        files.stream().map(f -> f.get("category").toString()).toList());
        LinkedHashMap<String, Object> result =
                new java.util.LinkedHashMap<String, Object>(fulfilment.detail(cid));
        result.put("facts", facts);
        result.put("files", files);
        result.put("missing", missing);
        if (facts.get("device") != null)
            result.put("dossier", fulfilment.dossier(actor, facts.get("device").toString()));
        return result;
    }

    /** 检查用户能否下载附件。无权下载时也提示找不到文件，避免泄露其他企业的附件信息。 */
    public EvidenceFile file(Actor actor, String id) {
        return evidence.read(actor, id).orElseThrow(() -> new IllegalArgumentException("未找到材料"));
    }

    /** 为整张服务单补选设备。先核对企业，再逐项检查这台设备是否已有同类申请尚未办完。 */
    @Transactional
    public void link(Actor actor, String cid, LinkOrder request) {
        String company =
                equipment
                        .lockCompany(actor, request.device())
                        .orElseThrow(() -> new IllegalArgumentException("设备不存在或无权访问"));
        Claim claim =
                claims.lock(actor, cid).orElseThrow(() -> new IllegalArgumentException("找不到申请"));
        check(request.revision() == claim.revision() && !Claim.closed(claim.state()), "状态已变更");
        for (String kind : evidence.siblings(claim.caseId())) {
            check(
                    cases.previous(request.device(), kind).stream().allMatch(Claim::closed),
                    "存在同类服务，请由客服合并核对");
        }
        check(evidence.link(claim.caseId(), company, request.device()), "订单已关联或客户不匹配");
        audit.event(cid, "补核订单", actor.name(), request.device());
    }

    /** 检查文件类型和大小，保存附件并记录上传人。系统不会执行附件内容，也不会把文件发给模型。 */
    @Transactional
    public void upload(Actor actor, String cid, String category, byte[] bytes) {
        Claim claim =
                claims.lock(actor, cid).orElseThrow(() -> new IllegalArgumentException("找不到申请"));
        check(!Claim.closed(claim.state()), "已结束的申请不可再上传");
        check(Set.of("申请函", "验收记录", "异常证据", "报价单", "收费凭证", "其他").contains(category), "材料类型不可用");
        check(bytes.length >= 12 && bytes.length <= 10485760, "单份材料上限 10 MiB");
        String hex = HexFormat.of().formatHex(bytes, 0, 12);
        String suffix =
                hex.startsWith("255044462d")
                        ? "pdf"
                        : hex.startsWith("89504e470d0a1a0a")
                                ? "png"
                                : hex.startsWith("ffd8ff")
                                        ? "jpg"
                                        : hex.substring(8, 16).equals("66747970") ? "mp4" : null;
        check(suffix != null, "支持 PDF、PNG、JPEG 和 MP4");
        try {
            String hash =
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            evidence.attach(actor, cid, category, new EvidenceFile(suffix, bytes), hash);
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        audit.event(cid, "补充材料", actor.name(), category);
    }

    /** 汇总当前用户能看到的办理记录，供“办理动态”页面展示。 */
    public List<Map<String, Object>> progress(Actor actor) {
        return evidence.progress(actor);
    }
}
