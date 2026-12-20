package com.aftersales.care.infrastructure.persistence;

import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.observability.tracing.AgentSpan;
import com.aftersales.care.observability.tracing.RunTrace;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 按运行编号串起客户问题、待办任务和每一步的处理记录。 */
@Repository
@RequiredArgsConstructor
public class JdbcRunTrace implements RunTrace {
    private final JdbcTemplate db;
    private final com.fasterxml.jackson.databind.ObjectMapper mapper;

    /** 保存本次对话识别的各项任务，供以后打开。用户真正提交时仍要重新检查权限和申请版本。 */
    public void plan(String run, com.aftersales.care.ontology.model.IntentPlan plan) {
        try {
            db.update(
                    "insert into conversation_plan values(?,?)",
                    run,
                    mapper.writeValueAsString(plan));
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("无法保存语义计划", ex);
        }
    }

    /** 按时间从近到远读取当前账号最近 150 次运行。页面上的成功率和耗时只根据这些记录计算。 */
    @Override
    public List<Map<String, Object>> runs(Actor actor) {
        return db.queryForList(
                "select t.*,p.plan_json from conversation_turn t left join conversation_plan p on p.run_id=t.id where t.owner_name=? order by t.created desc limit 150",
                actor.name());
    }

    /** 核对对话所属账号后，按执行顺序返回这次运行的各个步骤。 */
    @Override
    public List<Map<String, Object>> steps(Actor actor, String run) {
        return db.queryForList(
                "select r.* from run_step r join conversation_turn t on t.id=r.run_id where t.owner_name=? and t.id=? order by seq",
                actor.name(),
                run);
    }

    /** 记录这一步的结果和从指定起点到现在的耗时，同时把它添加到当前请求的追踪记录中。 */
    @Override
    public void step(String run, String stage, String outcome, long start) {
        AgentSpan.stage(stage);
        db.update(
                "insert into run_step(run_id,stage,outcome,elapsed_ms,created) values(?,?,?,?,?)",
                run,
                stage,
                outcome,
                System.currentTimeMillis() - start,
                System.currentTimeMillis());
    }
}
