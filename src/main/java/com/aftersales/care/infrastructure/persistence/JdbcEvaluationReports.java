package com.aftersales.care.infrastructure.persistence;

import com.aftersales.care.evaluation.report.EvaluationReports;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 按测试批次保存意图识别结果，方便查看最近几次规则修改是否引入误判。 */
@Repository
@RequiredArgsConstructor
public class JdbcEvaluationReports implements EvaluationReports {
    private final JdbcTemplate db;

    /** 列出最近 20 次意图识别测试结果，方便逐题对照。 */
    @Override
    public List<Map<String, Object>> recent() {
        return db.queryForList("select * from evaluation order by created desc limit 20");
    }

    /** 保存测试时间、测试题总数、答对的数量和每道题的差异。 */
    @Override
    public void recordResult(String id, int count, int passed, String details) {
        db.update(
                "insert into evaluation values(?,?,?,?,?)",
                id,
                System.currentTimeMillis(),
                count,
                passed,
                details);
    }
}
