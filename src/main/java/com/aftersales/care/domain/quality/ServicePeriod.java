package com.aftersales.care.domain.quality;

import java.time.LocalDate;
import java.time.ZoneId;

/** 按上海日期统计的一段时间。计入开始时刻，排除结束时刻，避免相邻两份报告重复计数。 */
public record ServicePeriod(long start, long end) {
    /** 从指定日期的零点往前取若干个完整自然日。例如结束日为 5 日、天数为 2，就统计 3 日和 4 日。 */
    public static ServicePeriod ending(LocalDate end, int days) {
        ZoneId zone = java.time.ZoneId.of("Asia/Shanghai");
        return new ServicePeriod(
                end.minusDays(days).atStartOfDay(zone).toInstant().toEpochMilli(),
                end.atStartOfDay(zone).toInstant().toEpochMilli());
    }
}
