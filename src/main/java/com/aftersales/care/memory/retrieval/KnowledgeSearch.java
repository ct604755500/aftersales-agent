package com.aftersales.care.memory.retrieval;

/** 查找能支持助手回答的资料，并给出可追溯到原文的文档编号。 */
public interface KnowledgeSearch {
    /** 搜索与问题有关的政策资料，返回可引用的原文片段。查不到时明确说明缺少依据。 */
    String policy(String query);
}
