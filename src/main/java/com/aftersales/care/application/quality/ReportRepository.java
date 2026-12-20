package com.aftersales.care.application.quality;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 读取日报所需的统计数据，并按报告日期保存结果。 */
public interface ReportRepository {
    /** 按服务单的提交时间统计这段时间收到的各类申请。 */
    List<Map<String, Object>> grouped(long from, long until);

    /** 按超时升级发生的时间统计有多少项申请超时。同一项只计一次。 */
    long escalated(long from, long until);

    /** 统计这段时间有至少两次维修申请的设备数，已撤回的申请不计入。 */
    int repeats(long from, long until);

    /** 投诉按提单日期统计，满意度按回访日期统计。这两项的样本数可能不同。 */
    Map<String, Object> indicators(long from, long until);

    /** 按日期保存日报。如果这一天已经生成过报告，就用本次结果更新它。 */
    void save(LocalDate day, long now, String body);

    /** 从最近一天开始返回日报，方便内部人员查看。 */
    List<Map<String, Object>> recent();
}
