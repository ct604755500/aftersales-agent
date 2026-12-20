package com.aftersales.care.agent.intent;

import com.aftersales.care.ontology.mapping.IntentVocabulary;
import com.aftersales.care.ontology.model.IntentPlan;
import com.aftersales.care.ontology.reasoning.IntentRules;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 识别客户话里的诉求和否定表达，例如区分“申请退款”和“先不要退款”。具体涉及哪台设备由 TaskPlanner 判断。 */
@Component
@RequiredArgsConstructor
public class IntentAnalyzer {
    private final IntentVocabulary vocabulary;
    private static final Pattern NEG =
            Pattern.compile("(不要|不想|别|不用|无需|不再|不能|暂缓|不需要|不申请|不退).{0,8}$");

    /**
     * 从客户的话中找出想办理和明确不要办理的事项。 例如“先别维修，我要退款”只保留退款草稿。遇到退款和换货两种相冲突的要求，先请客户选择。
     *
     * @param text 客户本轮输入的原话
     * @return 识别到的诉求、排除项和待确认的申请类型，尚未建单
     */
    public IntentPlan parse(String text) {
        Set<String> intents = new TreeSet<>(), negative = new TreeSet<>(), drafts = new TreeSet<>();
        for (String part : text.split("[，,。！!？?；;\\n]")) {
            Set<String> positive = new TreeSet<>();
            vocabulary
                    .aliases()
                    .forEach(
                            (alias, type) -> {
                                int i = part.indexOf(alias);
                                if (i < 0) return;
                                if (NEG.matcher(part.substring(0, i)).find()
                                        || part.contains("不退款") && type.equals("退款"))
                                    negative.add(type);
                                else positive.add(type);
                            });
            intents.addAll(positive);
            drafts.addAll(IntentRules.candidates(part, positive, vocabulary));
        }
        drafts.removeAll(negative);
        intents.removeAll(negative);
        if (vocabulary.incompatible(drafts)) {
            drafts.clear();
            intents.add("待澄清");
        }
        if (intents.isEmpty()) intents.add("待澄清");
        return new IntentPlan(intents, negative, drafts);
    }
}
