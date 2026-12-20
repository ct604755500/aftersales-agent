package com.aftersales.care.infrastructure.persistence;

import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.observability.metrics.TokenUsage;
import com.aftersales.care.observability.metrics.UsageLedger;
import java.math.BigDecimal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 每次模型请求都单独记账，分别保留调用时估算的费用和财务后来核实的金额。 */
@Repository
@RequiredArgsConstructor
public class JdbcUsageLedger implements UsageLedger {
    private final JdbcTemplate db;
    private final com.aftersales.care.application.model.CostSettings settings;

    /** 按用户和部门汇总由平台承担的调用费用。 对比助手版本时先把同一道题的多次模型调用加总。只要有一次无法估价，这道题就不计入平均费用。 */
    public Map<String, Object> overview() {
        return Map.of(
                "users",
                db.queryForList(
                        "select owner_name as label,count(*) as calls,sum(input_tokens+output_tokens) as tokens,sum(cost) as amount,sum(settled) as billed,count(*)-count(cost) as missing from invocation where payer='PLATFORM' group by owner_name order by tokens desc nulls last limit 100"),
                "departments",
                db.queryForList(
                        "select department as label,count(*) as calls,sum(input_tokens+output_tokens) as tokens,sum(cost) as amount,sum(settled) as billed,count(*)-count(cost) as missing from invocation where payer='PLATFORM' group by department order by tokens desc nulls last"),
                "versions",
                db.queryForList(
                        """
        select a.code,a.revision,count(*) as samples,sum(case when e.passed then 1 else 0 end) as passed,
        round(avg(e.elapsed_ms),0) as latency,round(avg(u.estimate),9) as estimate,count(u.estimate) as priced
        from model_evaluation e join agent_release a on e.release_id=a.id
        left join (select run_id,case when count(cost)=count(*) then sum(cost) end as estimate from invocation group by run_id) u on u.run_id=e.run_id
        group by a.code,a.revision order by a.code,a.revision desc
        """));
    }

    /** 调用明细最多展示最近 200 条。按模型、助手和密钥汇总时使用本人全部记录，另列缺少用量或价格的次数。 */
    @Override
    public Map<String, Object> usage(Actor actor) {
        return Map.of(
                "sessions",
                db.queryForList(
                        "select t.session_id,t.release_id,count(*) as calls,sum(i.input_tokens+i.output_tokens) as tokens,sum(i.cost) as amount,sum(i.settled) as settled,count(*)-count(i.cost) as unknowns from invocation i join conversation_turn t on i.run_id=t.id where i.owner_name=? group by t.session_id,t.release_id order by max(i.created) desc limit 100",
                        actor.name()),
                "rows",
                db.queryForList(
                        "select * from invocation where owner_name=? order by created desc limit 200",
                        actor.name()),
                "agentTotals",
                db.queryForList(
                        """
 select coalesce(t.agent,'unassigned') as agent,i.credential_id,count(*) as calls,sum(i.input_tokens+i.output_tokens) as tokens,sum(i.cost) as amount
 from invocation i left join conversation_turn t on t.id=i.run_id
 where i.owner_name=? group by t.agent,i.credential_id order by agent
 """,
                        actor.name()),
                "budgets",
                db.queryForList(
                        """
 select p.id,p.model,p.quota,coalesce(sum(i.input_tokens+i.output_tokens),0) as consumed
 from model_profile p left join invocation i on p.id=i.profile where p.owner_name=? group by p.id,p.model,p.quota
 """,
                        actor.name()),
                "totals",
                db.queryForList(
                        "select profile,count(*) as calls,sum(input_tokens) as inputs,sum(output_tokens) as outputs,sum(cost) as amount,count(*)-count(input_tokens) as unknowns from invocation where owner_name=? group by profile",
                        actor.name()));
    }

    /** 先列出最早发生且尚未核对的平台调用，避免旧账单一直被新记录挤出列表。 */
    public java.util.List<Map<String, Object>> pending() {
        return db.queryForList(
                "select id,created,status,cost,currency from invocation where payer='PLATFORM' and settled is null and status<>'RUNNING' order by created,id limit 100");
    }

    /** 登记实际费用、财务人员和账单行号，保留原估价以便对比。一个账单行号只能使用一次。 */
    public boolean settle(String request, BigDecimal amount, String reference, String reviewer) {
        try {
            return db.update(
                            "update invocation set settled=?,bill_ref=?,settled_by=?,settled_at=? where id=? and payer='PLATFORM' and settled is null and status<>'RUNNING'",
                            amount,
                            reference,
                            reviewer,
                            System.currentTimeMillis(),
                            request)
                    == 1;
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            throw new IllegalArgumentException("该账单行已确认");
        }
    }

    /** 累计这个模型配置已知的输入和输出 Token 数，供下次调用前检查额度。 */
    @Override
    public long consumed(String profile) {
        return db.queryForObject(
                "select coalesce(sum(input_tokens+output_tokens),0) from invocation where profile=?",
                Long.class,
                profile);
    }

    /** 每次请求模型前先建一条记录，保存调用人、运行编号、模型、密钥编号、当时的单价和费用承担方。 */
    @Override
    public void begin(
            String request, String run, String owner, String profile, String ref, long start) {
        if ("system".equals(profile)) {
            db.update(
                    "insert into invocation(id,run_id,owner_name,profile,credential_id,status,created,price_in,price_out,payer,department,model_name) values(?,?,?,?,?,'RUNNING',?,?,?,'PLATFORM',?,?)",
                    request,
                    run,
                    owner,
                    profile,
                    ref,
                    start,
                    settings.price("input"),
                    settings.price("output"),
                    settings.department(owner),
                    settings.model());
            return;
        }
        db.update(
                "insert into invocation(id,run_id,owner_name,profile,credential_id,status,created,price_in,price_out,payer,model_name) values(?,?,?,?,?,'RUNNING',?,(select price_in from model_profile where id=?),(select price_out from model_profile where id=?),'BYOK',(select model from model_profile where id=?))",
                request,
                run,
                owner,
                profile,
                ref,
                start,
                profile,
                profile,
                profile);
    }

    /** 调用结束后填写状态、用量、预估费用和耗时。供应商没有报告的数据保持为空。 */
    @Override
    public void finish(String request, String status, TokenUsage u, BigDecimal cost, long start) {
        db.update(
                "update invocation set input_tokens=?,output_tokens=?,cached=?,reasoning=?,cost=?,status=?,duration_ms=? where id=?",
                u == null ? null : u.inputTokens(),
                u == null ? null : u.outputTokens(),
                u == null ? null : u.cachedTokens(),
                u == null ? null : u.reasoningTokens(),
                cost,
                status,
                System.currentTimeMillis() - start,
                request);
    }

    /** 重启时把上次没记完的模型调用标为未知，避免误以为没有产生费用。 */
    @Override
    public void recover() {
        db.update("update invocation set status='UNKNOWN' where status='RUNNING'");
    }
}
