package com.aftersales.care.infrastructure.persistence;

import static com.aftersales.care.domain.shared.BusinessRules.check;
import static com.aftersales.care.domain.shared.Identifiers.id;

import com.aftersales.care.application.complaint.ClaimRepository;
import com.aftersales.care.application.complaint.ClaimView;
import com.aftersales.care.application.complaint.EventView;
import com.aftersales.care.domain.complaint.Claim;
import com.aftersales.care.domain.complaint.ClaimTransition;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 按企业和角色查询申请，更新前核对用户看到的版本，避免两次办理互相覆盖。 */
@Repository
@RequiredArgsConstructor
public class JdbcClaimRepository implements ClaimRepository {
    private final JdbcTemplate db;

    /** 列出当前用户可见的最近 500 项申请。尚未找到对应设备的服务单也会显示。 */
    @Override
    public List<ClaimView> list(Actor a) {
        return db.query(
"""
select c.*,s.summary,s.source_claim,s.creator,s.opened,s.device,s.company,e.label,e.site,e.sale_no,e.warranty_until
from claim c join service_case s on s.id=c.case_id left join equipment e on e.id=s.device
where s.company=? or ? order by c.updated desc,c.id limit 500
""",
                org.springframework.jdbc.core.DataClassRowMapper.newInstance(ClaimView.class),
                a.company(),
                a.staff());
    }

    /** 先通过服务单核对所属企业，再按操作顺序返回这项申请的处理记录。 */
    @Override
    public List<EventView> history(Actor a, String claim) {
        return db.query(
"""
select v.* from case_event v join claim c on v.claim_id=c.id join service_case s on c.case_id=s.id
where v.claim_id=? and (s.company=? or ?) order by seq
""",
                org.springframework.jdbc.core.DataClassRowMapper.newInstance(EventView.class),
                claim,
                a.company(),
                a.staff());
    }

    /** 查询申请时同时核对访问权限并锁定这条记录，防止检查版本时被其他人改动。 */
    @Override
    public Optional<Claim> lock(Actor actor, String id) {
        return db
                .query(
                        """
 select c.* from claim c join service_case s on c.case_id=s.id
 where c.id=? and (s.company=? or ?) for update
 """,
                        (r, i) ->
                                new Claim(
                                        id,
                                        r.getString("case_id"),
                                        r.getString("kind"),
                                        r.getString("state"),
                                        r.getString("assignee"),
                                        r.getInt("revision"),
                                        r.getObject("due_at", Long.class)),
                        id,
                        actor.company(),
                        actor.staff())
                .stream()
                .findFirst();
    }

    /** 检查指定时刻之后有没有催办记录。恰好发生在该时刻的催办不算在内。 */
    @Override
    public boolean remindedSince(String cid, long since) {
        return db.queryForObject(
                        "select count(*) from case_event where claim_id=? and action='催办' and happened>?",
                        Integer.class,
                        cid,
                        since)
                > 0;
    }

    /** 找出最后一次送审或升级的操作人。禁止自审时要核对这个人，而非最初提单的客户。 */
    @Override
    public String reviewRequester(String cid) {
        return db.queryForObject(
                "select actor from case_event where claim_id=? and action in ('升级','送审') order by seq desc limit 1",
                String.class,
                cid);
    }

    /** 排除当前申请和已经结束的记录，再查同一设备有没有其他同类申请正在办理。 */
    @Override
    public boolean hasOtherOpenClaim(Claim claim) {
        return db.queryForObject(
                        "select count(*) from claim c join service_case s on c.case_id=s.id where s.device=(select device from service_case where id=?) and c.kind=? and c.id<>? and state not in ('已完成','已拒绝','已撤回')",
                        Integer.class,
                        claim.caseId(),
                        claim.kind(),
                        claim.id())
                > 0;
    }

    /** 仅当申请编号和版本号都匹配时才保存修改并把版本号加一。如果别人先改过，要求刷新后重试。 */
    @Override
    public void update(Claim claim, ClaimTransition change, long now) {
        check(
                db.update(
                                "update claim set state=?,assignee=?,revision=revision+1,due_at=?,updated=? where id=? and revision=?",
                                change.state(),
                                change.owner(),
                                change.due(),
                                now,
                                claim.id(),
                                claim.revision())
                        == 1,
                "申请已变更");
    }

    /** 只取用户有权查看的这台设备最近 20 项申请，向助手提供单号、类型、进度和负责人。 */
    @Override
    public List<String> snapshot(Actor actor, String device) {
        return db.query(
                """
 select c.case_id,c.kind,c.state,c.assignee from claim c join service_case s on c.case_id=s.id
 join equipment e on e.id=s.device where s.device=? and (s.company=? or ?) order by c.updated desc,c.id limit 20
 """,
                (r, i) ->
                        String.join(
                                " · ",
                                r.getString("case_id"),
                                r.getString("kind"),
                                r.getString("state"),
                                r.getString("assignee")),
                device,
                actor.company(),
                actor.staff());
    }
}
