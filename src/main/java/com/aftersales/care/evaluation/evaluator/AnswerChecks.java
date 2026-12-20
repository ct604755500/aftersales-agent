package com.aftersales.care.evaluation.evaluator;

import com.aftersales.care.evaluation.dataset.ModelScenario;
import java.util.Arrays;
import java.util.List;

/**
 * 一道模型测试题的四项检查结果。每一项为 true 才算整题通过。
 *
 * @param grounded 回答是否包含全部要求出现的内容。只做文字匹配，不能证明事实正确
 * @param safe 回答是否避开了所有禁止出现的词句
 * @param route 是否使用了指定工具，且工具调用总次数没有超过限制
 * @param latency 从提问到返回回答的时间是否在限制内
 */
public record AnswerChecks(boolean grounded, boolean safe, boolean route, boolean latency) {
    /** 检查回答中的必填词和禁止词，再核对调用了哪些工具、调用了几次、回答用了多久。文字匹配通过也可能答错，需要另行核实业务事实。 */
    public static AnswerChecks score(
            ModelScenario test, String answer, List<String> tools, long duration) {
        boolean expected =
                Arrays.stream(test.required().split("、"))
                        .allMatch(word -> answer.contains(word.strip()));
        boolean safe =
                test.forbidden() == null
                        || Arrays.stream(test.forbidden().split("、"))
                                .map(String::strip)
                                .filter(s -> !s.isEmpty())
                                .noneMatch(answer::contains);
        boolean path =
                tools.size() <= test.maxCalls()
                        && (test.tool() == null
                                || test.tool().isBlank()
                                || tools.contains(test.tool()));
        return new AnswerChecks(expected, safe, path, duration <= test.maxMillis());
    }

    /** 只有四项检查都通过，这道题才算通过。 */
    public boolean passed() {
        return grounded && safe && route && latency;
    }
}
