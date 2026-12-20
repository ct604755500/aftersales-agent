package com.aftersales.care.infrastructure.persistence;

import static com.aftersales.care.observability.tracing.TraceContext.trace;

import com.aftersales.care.observability.audit.CaseAudit;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 将操作记录写入售后时间线，使办理进度和审计记录保持一致。 */
@Repository
@RequiredArgsConstructor
public class JdbcCaseAudit implements CaseAudit {
    private final JdbcTemplate db;

    /** 把谁在什么时候做了什么记入申请的时间线，并带上请求追踪号。办理失败时这条记录也会撤销。 */
    @Override
    public void event(String cid, String action, String actor, String note) {
        db.update(
                "insert into case_event(claim_id,action,actor,note,happened,trace) values(?,?,?,?,?,?)",
                cid,
                action,
                actor,
                note,
                System.currentTimeMillis(),
                trace());
    }
}
