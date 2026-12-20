package com.aftersales.care.application.quality;

import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.domain.quality.ServicePeriod;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 生成售后日报，按相同的时间范围比较投诉、维修、超时和回访情况。 */
@Service
@RequiredArgsConstructor
public class QualityReports {
    private final ReportRepository repository;

    /** 供内部人员查看最近生成的售后日报。 */
    public List<Map<String, Object>> list(Actor actor) {
        actor.requireStaff();
        return repository.recent();
    }

    /** 按定时任务的统计规则立即生成今天的日报。已生成过就更新同一份报告。 */
    @Transactional
    public void generate(Actor actor) {
        actor.requireStaff();
        daily();
    }

    /** 每天上海时间凌晨 1 点 05 分生成日报。同一天再次执行时只更新内容。 */
    @Scheduled(cron = "0 5 1 * * *", zone = "Asia/Shanghai")
    @Transactional
    public void daily() {
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
        repository.save(today, System.currentTimeMillis(), summary(today));
    }

    /** 统计到昨天为止的完整数据，比较相邻两个 30 天、上个完整周和最近两个完整月的情况。 */
    public String summary(LocalDate today) {
        LocalDate month = today.withDayOfMonth(1);
        LocalDate monday =
                today.with(
                        java.time.temporal.TemporalAdjusters.previousOrSame(
                                java.time.DayOfWeek.MONDAY));
        return "截至 "
                + today.minusDays(1)
                + "（完整自然日）\n"
                + period("近 30 日", ServicePeriod.ending(today, 30))
                + "\n"
                + period("前 30 日", ServicePeriod.ending(today.minusDays(30), 30))
                + "\n"
                + period("上个完整周", ServicePeriod.ending(monday, 7))
                + "\n"
                + period(
                        "上月 " + month.minusMonths(1).getMonthValue() + "月",
                        ServicePeriod.ending(month, month.minusMonths(1).lengthOfMonth()))
                + "\n"
                + period(
                        "前月 " + month.minusMonths(2).getMonthValue() + "月",
                        ServicePeriod.ending(
                                month.minusMonths(1), month.minusMonths(2).lengthOfMonth()))
                + "\n满意度按回访日统计（1–5 分，低于 3 分为低分）。当前处理人不代表责任方。"
                + "\n按申请类型统计受理量。超时按发生日期计，重复维修按非撤回申请设备数计。无样本不能推断故障原因。";
    }

    /** 汇总这段时间内的申请、超时、重复维修、投诉和回访。没有维修样本时不计算重复维修率。 */
    private String period(String label, ServicePeriod p) {
        String groups =
                repository.grouped(p.start(), p.end()).stream()
                        .map(r -> r.get("kind") + " " + r.get("total"))
                        .collect(Collectors.joining("、"));
        Map<String, Object> info = repository.indicators(p.start(), p.end());
        int count = ((Number) info.get("维修设备")).intValue();
        int repeat = repository.repeats(p.start(), p.end());
        return label
                + "  "
                + (groups.isBlank() ? "无新申请" : groups)
                + "，超时事项 "
                + repository.escalated(p.start(), p.end())
                + "，重复维修设备 "
                + repeat
                + "/"
                + count
                + "（"
                + (count == 0
                        ? "无样本"
                        : String.format(java.util.Locale.ROOT, "%.1f%%", 100.0 * repeat / count))
                + "），投诉 "
                + info.get("投诉分布")
                + "，回访 "
                + info.get("回访");
    }
}
