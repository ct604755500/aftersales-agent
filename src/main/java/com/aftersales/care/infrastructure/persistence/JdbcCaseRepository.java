package com.aftersales.care.infrastructure.persistence;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.application.aftersales.CaseRepository;
import com.aftersales.care.application.aftersales.OpenCase;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 把一次提单拆成一张服务单和多项申请，并保留首次提交的数据供重试时核对。 */
@Repository
@RequiredArgsConstructor
public class JdbcCaseRepository implements CaseRepository {
    private final JdbcTemplate db;

    /** 判断重复提交时只和第一次选的设备比较。客服后来补录的设备不能改变原请求的含义。 */
    @Override
    public Optional<String> replay(Actor a, OpenCase order) {
        List<Map<String, Object>> prior =
                db.queryForList(
                        "select s.id,s.summary,s.submitted_device,s.source_claim,p.case_id,p.impact,p.expected,p.site from service_case s left join intake_snapshot p on s.id=p.case_id where creator=? and request_id=?",
                        a.name(),
                        order.requestId());
        if (!prior.isEmpty()) {
            Map<String, Object> old = prior.getFirst();
            List<String> types =
                    db.queryForList(
                            "select kind from claim where case_id=?", String.class, old.get("id"));
            check(
                    order.summary().equals(old.get("summary"))
                            && order.device()
                                    .equals(Objects.toString(old.get("submitted_device"), ""))
                            && Objects.equals(order.sourceClaim(), old.get("source_claim"))
                            && (old.get("case_id") == null
                                    || Objects.equals(order.impact(), old.get("impact"))
                                            && Objects.equals(order.expected(), old.get("expected"))
                                            && Objects.equals(order.site(), old.get("site")))
                            && Set.copyOf(types).equals(Set.copyOf(order.kinds())),
                    "请求号已用于其他内容");
            return Optional.of(old.get("id").toString());
        }
        return Optional.empty();
    }

    /** 同时保存首次提交的设备和当前关联的设备。以后补录订单时只改当前关联的设备。 */
    @Override
    public void insert(String number, OpenCase order, Actor a, long now, String company) {
        db.update(
                "insert into service_case(id,device,summary,opened,creator,request_id,company,source_claim,submitted_device) values(?,?,?,?,?,?,?,?,?)",
                number,
                order.device().isBlank() ? null : order.device(),
                order.summary(),
                now,
                a.name(),
                order.requestId(),
                company,
                order.sourceClaim(),
                order.device().isBlank() ? null : order.device());
        db.update(
                "insert into intake_snapshot values(?,?,?,?)",
                number,
                order.impact(),
                order.expected(),
                order.site());
    }

    /** 从最近一次开始查这台设备的同类申请。退款和换货要一起查，避免两种业务同时办理。 */
    @Override
    public List<String> previous(String device, String kind) {
        return db.queryForList(
"""
select c.state from claim c join service_case s on c.case_id=s.id where s.device=? and
(kind=? or (kind in ('退款','换货') and ? in ('退款','换货'))) order by updated desc
""",
                String.class,
                device,
                kind,
                kind);
    }

    /** 为每项诉求创建一条待受理记录，初始版本为 0。创建服务单失败时不保留这些记录。 */
    @Override
    public void insertClaim(
            String cid, String number, String kind, String owner, long now, long deadline) {
        db.update(
                "insert into claim values(?,?,?,?,?,?,?,?)",
                cid,
                number,
                kind,
                "待受理",
                owner,
                0,
                deadline,
                now);
    }
}
