package com.aftersales.care.ontology.reasoning;

import com.aftersales.care.ontology.mapping.IntentVocabulary;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 根据客户的表达判断要不要准备申请。例如询问能否退款时，先回答条件，不生成退款申请。 */
public final class IntentRules {
    /** 只判断当前分句想办什么，不在不同请求之间保留识别结果。 */
    private IntentRules() {}

    private static final Pattern REQUEST = Pattern.compile("申请|安排|我要|要求|帮我|报修|投诉|请派|想要");
    private static final Pattern CONSULTATION =
            Pattern.compile("能否|能不能|可否|是否|可以.{0,8}吗|能.{0,8}吗|想了解|咨询|如果|假如");

    /** 判断这句话是否明确要求新建申请。例如“能退款吗”是在咨询，“请帮我申请退款”才需要准备草稿。 */
    public static Set<String> candidates(
            String part, Set<String> positive, IntentVocabulary vocabulary) {
        if (!REQUEST.matcher(part).find()
                || CONSULTATION.matcher(part).find()
                || positive.stream().anyMatch(kind -> !vocabulary.application(kind)))
            return Set.of();
        return positive.stream().filter(vocabulary::application).collect(Collectors.toSet());
    }
}
