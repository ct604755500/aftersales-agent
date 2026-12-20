package com.aftersales.care.infrastructure.persistence;

import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.evaluation.dataset.ModelScenario;
import com.aftersales.care.evaluation.evaluator.AnswerChecks;
import com.aftersales.care.evaluation.report.ModelResults;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 把一道测试题的判断结果与实际对话关联起来，以便对比工具调用次数、响应时间和用量。 */
@Repository
@RequiredArgsConstructor
public class JdbcModelResults implements ModelResults {
    private final JdbcTemplate db;

    /** 通过运行编号关联测试要求、回答检查结果、工具次数和总耗时。评测记录不保存密钥原文。 */
    @Override
    public void save(
            Actor actor,
            ModelScenario test,
            String run,
            AnswerChecks score,
            long elapsed,
            int calls) {
        db.update(
                "insert into model_evaluation(run_id,owner_name,release_id,profile,required_terms,forbidden_terms,required_tool,max_calls,max_millis,grounded,safe,route,latency,passed,elapsed_ms,calls,created) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                run,
                actor.name(),
                test.release(),
                test.model(),
                test.required(),
                test.forbidden(),
                test.tool(),
                test.maxCalls(),
                test.maxMillis(),
                score.grounded(),
                score.safe(),
                score.route(),
                score.latency(),
                score.passed(),
                elapsed,
                calls,
                System.currentTimeMillis());
    }

    /** 列出本人最近 100 次模型测试，附上测试问题、助手版本和这次回答消耗的 Token。 */
    @Override
    public List<Map<String, Object>> recent(Actor actor) {
        return db.queryForList(
                """
 select e.*,t.question,t.device,r.title,r.revision,(select sum(i.input_tokens+i.output_tokens) from invocation i where i.run_id=e.run_id) as tokens
 from model_evaluation e join conversation_turn t on t.id=e.run_id join agent_release r on e.release_id=r.id
 where e.owner_name=? order by e.created desc limit 100
 """,
                actor.name());
    }
}
