package com.aftersales.care.infrastructure.persistence;

import com.aftersales.care.application.quality.ReportRepository;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 按统计日期汇总不同来源的售后记录，区分提交申请、超时升级和回访的发生时间。 */
@Repository
@RequiredArgsConstructor
public class JdbcReportRepository implements ReportRepository {
    private final JdbcTemplate db;

    /** 按服务单的创建时间统计各类申请数。计入起始时刻，不计结束时刻，避免相邻时段重复统计。 */
    @Override
    public List<Map<String, Object>> grouped(long from, long until) {
        return db.queryForList(
                "select kind,count(*) as total from claim c join service_case s on s.id=c.case_id where s.opened>=? and s.opened<? group by kind order by kind",
                from,
                until);
    }

    /** 按升级实际发生时间统计超时申请。一个时间段内同一申请多次超时只算一项。 */
    @Override
    public long escalated(long from, long until) {
        return db.queryForObject(
                "select count(distinct claim_id) from case_event where action='超时升级' and happened>=? and happened<?",
                Long.class,
                from,
                until);
    }

    /** 统计至少提交过两次维修申请的设备数量。忽略没有关联设备和已经撤回的申请。 */
    @Override
    public int repeats(long from, long until) {
        return db.queryForObject(
                "select count(*) from (select s.device from claim c join service_case s on c.case_id=s.id where s.device is not null and c.kind='维修' and c.state<>'已撤回' and s.opened>=? and s.opened<? group by s.device having count(*)>1) x",
                Integer.class,
                from,
                until);
    }

    /** 分别统计维修设备、投诉分布和回访评分。投诉中的当前处理人只表示谁在跟进，不能据此认定责任归属。 */
    @Override
    public Map<String, Object> indicators(long from, long until) {
        LinkedHashMap<String, Object> result = new java.util.LinkedHashMap<String, Object>();
        result.put(
                "维修设备",
                db.queryForObject(
                        "select count(distinct s.device) from claim c join service_case s on c.case_id=s.id where c.kind='维修' and c.state<>'已撤回' and s.opened>=? and s.opened<?",
                        Long.class,
                        from,
                        until));
        result.put(
                "投诉分布",
                db.queryForList(
                        "select d.category as 分类,c.assignee as 当前处理人,count(*) as 件数 from complaint_detail d join claim c on d.claim_id=c.id join service_case s on s.id=c.case_id where s.opened>=? and s.opened<? group by d.category,c.assignee order by count(*) desc,d.category,c.assignee",
                        from,
                        until));
        result.put(
                "回访",
                db.queryForMap(
                        "select count(*) as 样本量,round(avg(cast(rating as decimal(10,2))),2) as 平均分,sum(case when rating<3 then 1 else 0 end) as 低分 from followup_result where happened>=? and happened<?",
                        from,
                        until));
        return result;
    }

    /** 先更新今天已有的报告。如果今天还没有生成报告，就新增一份。 */
    @Override
    public void save(LocalDate day, long now, String body) {
        if (db.update(
                        "update quality_report set created=?,body=? where report_day=?",
                        now,
                        body,
                        day)
                == 0) db.update("insert into quality_report values(?,?,?)", day, now, body);
    }

    /** 从最近的报告日开始，最多读取 30 份日报。 */
    @Override
    public List<Map<String, Object>> recent() {
        return db.queryForList("select * from quality_report order by report_day desc limit 30");
    }
}
