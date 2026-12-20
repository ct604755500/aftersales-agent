package com.aftersales.care.memory.extraction;

import java.util.List;
import java.util.Map;

/** 为结案归档提供申请版本和操作记录，只选取允许写入长期记忆的内容。 */
public interface ArchiveRepository {
    /** 找出已经办结、仍在等待审核的申请，供主管决定是否归档。 */
    Map<String, Object> completed(String claim);

    /** 只提取要写入长期记忆的操作名称和时间，不复制客户填写的原文。 */
    List<Map<String, Object>> timeline(String claim);
}
