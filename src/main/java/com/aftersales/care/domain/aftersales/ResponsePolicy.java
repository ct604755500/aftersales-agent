package com.aftersales.care.domain.aftersales;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import java.time.*;
import java.time.LocalDate;
import java.util.*;
import java.util.Set;

/**
 * 决定何时提醒、升级和回访。开启工作日历后，按上海日期跳过周末和指定假期，工作日全天计时。
 *
 * @param revision 规则版本号，防止两名管理员相互覆盖设置
 * @param acceptHours 从受理开始，多少小时还没接单就提醒
 * @param contactHours 从受理开始，多少小时还未联系客户就提醒
 * @param defaultHours 合同未约定响应时限时，默认多少小时后算超时
 * @param visitHours 客户确认完成后再过多少小时回访，周末和假期也计时
 * @param workingDays 是否只计算工作日
 * @param holidays 额外排除的日期，例如 2026-10-01,2026-10-02
 */
public record ResponsePolicy(
        int revision,
        int acceptHours,
        int contactHours,
        int defaultHours,
        int visitHours,
        boolean workingDays,
        String holidays) {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** 未接单提醒应早于未联系提醒，两者都要早于默认截止时间。同时检查回访间隔和假期格式。 */
    public ResponsePolicy {
        check(
                revision >= 0
                        && acceptHours >= 1
                        && contactHours > acceptHours
                        && defaultHours > contactHours
                        && defaultHours <= 8760
                        && visitHours >= 1
                        && visitHours <= 8760,
                "请按接单、联系、超时递增设置小时数，回访及超时最多一年");
        holidays = Objects.toString(holidays, "").strip();
        check(holidays.length() <= 1500, "假期设置过长");
        dates(holidays);
    }

    /** 把填写的假期转成日期并去掉重复项。如果日期格式不对，提示正确的填写方式。 */
    private static Set<LocalDate> dates(String raw) {
        Set<LocalDate> result = new HashSet<>();
        try {
            if (!raw.isBlank())
                for (String part : raw.split("[,，\\s]+")) result.add(LocalDate.parse(part));
        } catch (DateTimeException ex) {
            throw new IllegalArgumentException("假期使用 yyyy-MM-dd，逗号分隔");
        }
        return result;
    }

    /** 从指定时间开始，按本次采用的规则推算截止时间，不修改已排好的任务。 */
    public long deadline(long start, int hours) {
        check(hours >= 1 && hours <= 87600, "合同期限超出支持范围");
        return advance(start, Duration.ofHours(hours).toMillis());
    }

    /** 从恢复办理的时刻开始，继续计算剩余时间。启用工作日历时跳过周末和指定假期。 */
    public long advance(long start, long remaining) {
        if (!workingDays) return start + remaining;
        Set<LocalDate> excluded = dates(holidays);
        while (remaining > 0) {
            LocalDate current = Instant.ofEpochMilli(start).atZone(ZONE).toLocalDate();
            long next = current.plusDays(1).atStartOfDay(ZONE).toInstant().toEpochMilli();
            if (current.getDayOfWeek().getValue() < 6 && !excluded.contains(current)) {
                if (next - start >= remaining) return start + remaining;
                remaining -= next - start;
            }
            start = next;
        }
        return start;
    }

    /** 计算从暂停时刻到原截止时间还剩多少有效办理时间，恢复时只补回这部分时间。 */
    public long remaining(long now, long due) {
        if (!workingDays) return Math.max(0, due - now);
        long total = 0;
        Set<LocalDate> excluded = dates(holidays);
        while (now < due) {
            LocalDate current = Instant.ofEpochMilli(now).atZone(ZONE).toLocalDate();
            long next =
                    Math.min(
                            due, current.plusDays(1).atStartOfDay(ZONE).toInstant().toEpochMilli());
            if (current.getDayOfWeek().getValue() < 6 && !excluded.contains(current))
                total += next - now;
            now = next;
        }
        return total;
    }
}
