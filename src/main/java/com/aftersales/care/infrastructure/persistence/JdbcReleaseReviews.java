package com.aftersales.care.infrastructure.persistence;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.application.catalog.ReleaseReviews;
import java.util.*;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 将送审版本和评测记录一一对应。只有审核通过的版本才对获准使用的用户开放。 */
@Repository
@RequiredArgsConstructor
public class JdbcReleaseReviews implements ReleaseReviews {
    private final JdbcTemplate db;

    /** 锁定草稿，检查送审人是否先单独调试成功，再通过最近一次同版本评测。 只运行评测不算单独调试。开启知识工具时，评测还必须明确要求调用该工具。 */
    public boolean submit(String id, String applicant) {
        if (db.queryForList("select id from agent_release where id=? and draft=true for update", id)
                .isEmpty()) return false;
        List<Map<String, Object>> rows =
                db.queryForList(
                        """
            select e.run_id,e.passed,e.required_tool,a.knowledge_tool from model_evaluation e join agent_release a on a.id=e.release_id
            where e.release_id=? and e.owner_name=? and exists(
              select 1 from conversation_turn t where t.release_id=e.release_id and t.owner_name=e.owner_name and t.status='OK' and t.created<=e.created
              and not exists(select 1 from model_evaluation other where other.run_id=t.id)
            ) order by e.created desc,e.run_id desc limit 1
            """,
                        id,
                        applicant);
        if (rows.isEmpty()) return false;
        Map<String, Object> row = rows.getFirst();
        if (!Boolean.TRUE.equals(row.get("passed"))
                || Boolean.TRUE.equals(row.get("knowledge_tool"))
                        && !"knowledge_lookup".equals(row.get("required_tool"))) return false;
        return db.update(
                        "insert into release_review(release_id,test_run,applicant,submitted,outcome) select ?,?,?,?,'PENDING' where not exists(select 1 from release_review where release_id=?)",
                        id,
                        row.get("run_id"),
                        applicant,
                        System.currentTimeMillis(),
                        id)
                == 1;
    }

    /** 向审核人展示助手配置和评测指标，不提供测试问题、模型回答或密钥。 */
    public List<Map<String, Object>> queue() {
        return db.queryForList(
                """
           select a.id,a.code,a.revision,a.title,a.prompt,a.skill,a.knowledge,a.model_policy,a.knowledge_tool,a.retain_context,a.compact,
           r.submitted,r.applicant,r.test_run,e.required_tool,e.elapsed_ms,e.calls,e.passed
           from release_review r join agent_release a on a.id=r.release_id join model_evaluation e on e.run_id=r.test_run
           where r.outcome='PENDING' order by r.submitted limit 100
           """);
    }

    /** 只允许一名审核人处理待审版本。审核通过和正式发布一起保存，驳回则保留草稿及意见。 */
    public boolean decide(String id, String reviewer, boolean approved, String opinion) {
        if (db.update(
                        "update release_review set outcome=?,reviewer=?,decided=?,opinion=? where release_id=? and outcome='PENDING' and applicant<>?",
                        approved ? "APPROVED" : "REJECTED",
                        reviewer,
                        System.currentTimeMillis(),
                        opinion,
                        id,
                        reviewer)
                != 1) return false;
        if (approved)
            check(
                    db.update("update agent_release set draft=false where id=? and draft=true", id)
                            == 1,
                    "版本状态已改变");
        return true;
    }
}
