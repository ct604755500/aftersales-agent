package com.aftersales.care.evaluation.dataset;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.util.List;
import org.springframework.core.io.ClassPathResource;

/** 提供本地规则评测使用的问题和标准答案。 */
public final class IntentDataset {
    /** 从应用自带的文件读取测试题，无需为每次评测保留一份可修改的题库。 */
    private IntentDataset() {}

    /** 按 UTF-8 逐行读取测试题。每行依次是客户原话、应识别的诉求和应生成的草稿类型。 */
    public static List<String> rows() throws IOException {
        return new ClassPathResource("evaluation.tsv").getContentAsString(UTF_8).lines().toList();
    }
}
