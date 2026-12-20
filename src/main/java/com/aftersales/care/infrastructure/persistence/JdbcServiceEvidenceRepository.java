package com.aftersales.care.infrastructure.persistence;

import static com.aftersales.care.domain.shared.Identifiers.id;

import com.aftersales.care.application.aftersales.EvidenceFile;
import com.aftersales.care.application.aftersales.ServiceEvidenceRepository;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 核对订单归属，保存售后材料和归档审核进度。读取材料时按申请所属企业检查权限。 */
@Repository
@RequiredArgsConstructor
public class JdbcServiceEvidenceRepository implements ServiceEvidenceRepository {
    private final JdbcTemplate db;

    /** 核对原申请的所属企业和设备。没有绑定设备时，统一按空编号比较。 */
    @Override
    public boolean linkable(String cid, String company, String device) {
        return db.queryForObject(
                        "select count(*) from service_case s join claim c on c.case_id=s.id where c.id=? and s.company=? and coalesce(s.device,'')=?",
                        Integer.class,
                        cid,
                        company,
                        device)
                == 1;
    }

    /** 按固定顺序锁定同一服务单上的申请，返回各申请类型，供补录订单前逐项查重。 */
    @Override
    public List<String> siblings(String caseId) {
        return db.queryForList(
                "select kind from claim where case_id=? order by id for update",
                String.class,
                caseId);
    }

    /** 企业一致且服务单还没有设备时才能补录。保存后所有关联申请的版本号加一，旧页面必须刷新。 */
    @Override
    public boolean link(String caseId, String company, String device) {
        int n =
                db.update(
                        "update service_case set device=? where id=? and company=? and device is null",
                        device,
                        caseId,
                        company);
        if (n == 1) db.update("update claim set revision=revision+1 where case_id=?", caseId);
        return n == 1;
    }

    /** 按上传时间列出材料信息。文件内容等用户通过下载权限检查后再读取。 */
    @Override
    public List<Map<String, Object>> documents(String cid) {
        return db.queryForList(
                "select id,category,suffix,digest,created,owner_name from service_attachment where claim_id=? order by created",
                cid);
    }

    /** 从附件查到所属申请和企业。用户有权访问时，返回文件扩展名和文件内容。 */
    @Override
    public Optional<EvidenceFile> read(Actor actor, String id) {
        return db
                .query(
                        "select a.suffix,a.payload from service_attachment a join claim c on a.claim_id=c.id join service_case s on c.case_id=s.id where a.id=? and (s.company=? or ?)",
                        (r, i) -> new EvidenceFile(r.getString(1), r.getBytes(2)),
                        id,
                        actor.company(),
                        actor.staff())
                .stream()
                .findFirst();
    }

    /** 保存附件和文件摘要。同一申请重复上传相同内容时，由数据库阻止第二次保存。 */
    @Override
    public void attach(Actor actor, String cid, String category, EvidenceFile file, String hash) {
        db.update(
                "insert into service_attachment values(?,?,?,?,?,?,?,?)",
                id(),
                cid,
                category,
                file.suffix(),
                hash,
                file.content(),
                System.currentTimeMillis(),
                actor.name());
    }

    /** 在当前用户可查看的范围内，查询销售单、保修截止日和同一企业这台设备已完成的维修次数。 */
    @Override
    public Optional<Map<String, Object>> details(Actor actor, String cid) {
        return db
                .queryForList(
                        """
 select c.kind,c.case_id,s.device,s.company,e.sale_no,e.warranty_until,
 (select count(*) from claim h join service_case x on x.id=h.case_id where x.company=s.company and x.device=s.device and h.kind='维修' and h.state='已完成') as repairs
 from claim c join service_case s on c.case_id=s.id left join equipment e on s.device=e.id
 where c.id=? and (s.company=? or ?)
 """,
                        cid,
                        actor.company(),
                        actor.staff())
                .stream()
                .findFirst();
    }

    /** 客户首次确认后创建待审核记录。再次确认时改用新的申请版本，并清除上次的审核人。 */
    @Override
    public void queueReview(String cid, int revision, long now) {
        if (db.update(
                        "update knowledge_review set revision=?,status='PENDING',reviewed_by=null,updated=? where claim_id=?",
                        revision,
                        now,
                        cid)
                == 0)
            db.update(
                    "insert into knowledge_review values(?,?,'PENDING',null,?)",
                    cid,
                    revision,
                    now);
    }

    /** 申请重新打开时取消这次归档审核。已经写入外部服务的文件不会在这里删除。 */
    @Override
    public void cancelReview(String cid, long now) {
        db.update(
                "update knowledge_review set status='CANCELLED',updated=? where claim_id=?",
                now,
                cid);
    }

    /** 列出最近更新的 100 条归档审核记录，同时显示申请类型和设备信息。 */
    @Override
    public List<Map<String, Object>> reviews() {
        return db.queryForList(
                "select k.*,c.kind,s.device from knowledge_review k join claim c on k.claim_id=c.id join service_case s on s.id=c.case_id order by updated desc limit 100");
    }

    /** 只有同一版本仍在等待审核时才保存归档结果，避免旧请求覆盖重新结案后的审核记录。 */
    @Override
    public boolean mark(String cid, String actor, String status, int revision) {
        return db.update(
                        "update knowledge_review set status=?,reviewed_by=?,updated=? where claim_id=? and revision=? and status='PENDING'",
                        status,
                        actor,
                        System.currentTimeMillis(),
                        cid,
                        revision)
                == 1;
    }

    /** 从最新操作开始列出最多 100 条可见动态。旁边显示的是申请现在的状态，可能与操作发生时不同。 */
    @Override
    public List<Map<String, Object>> progress(Actor actor) {
        return db.queryForList(
                """
 select v.seq,v.claim_id,v.actor,v.action,v.happened,c.state from case_event v join claim c on c.id=v.claim_id
 join service_case s on c.case_id=s.id where s.company=? or ? order by v.seq desc limit 100
 """,
                actor.company(),
                actor.staff());
    }
}
