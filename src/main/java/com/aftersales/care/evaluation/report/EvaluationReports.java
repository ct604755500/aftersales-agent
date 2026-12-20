package com.aftersales.care.evaluation.report;

import java.util.List;
import java.util.Map;

/** 保存每次规则测试的成绩和答错的题目，便于比较前后两次结果。 */
public interface EvaluationReports {
    /** 从最近一次开始列出意图识别测试，方便比较各次结果。 */
    List<Map<String, Object>> recent();

    /** 保存本次测试的题数、通过数和每道题的差异，方便排查误判。 */
    void recordResult(String id, int count, int passed, String details);
}
