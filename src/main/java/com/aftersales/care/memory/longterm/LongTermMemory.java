package com.aftersales.care.memory.longterm;

import java.util.Map;

/** 按设备保存和读取经过筛选的结案历史，供后续对话查询。 */
public interface LongTermMemory {
    /** 读取一台设备的历史摘要、概览和相关记录。调用前要先确认用户能查看这台设备。 */
    Map<String, String> recall(String device, String query);

    /** 把去除敏感信息的结案摘要写入设备目录。重试同一版本时要用原文件名，避免生成重复记录。 */
    void archive(String device, String file, String body);
}
