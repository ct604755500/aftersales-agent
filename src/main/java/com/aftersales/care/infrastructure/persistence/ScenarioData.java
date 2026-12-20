package com.aftersales.care.infrastructure.persistence;

import java.time.LocalDate;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 给本地示例库补充可以互相核对的订单、维修、投诉和退款历史，不覆盖用户已有的申请。 */
@Component
@Order(20)
@RequiredArgsConstructor
@ConditionalOnProperty(name = "care.seed", havingValue = "true")
public class ScenarioData implements ApplicationRunner {
    private final JdbcTemplate db;

    /** 新建本地库和升级旧库共用一条初始化标记。整组样例一起写入，失败时全部撤销，重启后不会重复添加。 */
    @Transactional
    public void run(ApplicationArguments args) {
        if (db.queryForObject(
                        "select count(*) from scenario_seed where id='sales-v1'", Integer.class)
                > 0) return;
        if (db.queryForObject(
                        "select count(*) from equipment where company='华东钣金' and id in ('LH-001','LH-002','LH-003')",
                        Integer.class)
                != 3) return;
        db.update("insert into scenario_seed values('sales-v1')");
        db.update("insert into customer_account values('HD','华东钣金','华东'),('XY','新远制造','华北')");
        db.update(
                "insert into customer_contact values('HD-1','HD','陈工','设备负责人',true),('HD-2','HD','刘主任','车间主任',true),('HD-3','HD','原采购员','离岗',false),('XY-1','XY','王工','生产负责人',true)");
        db.update(
                "insert into field_engineer values('E01','张工','华东','维修',4,true),('E02','周工','华东','维修',3,true),('E03','王工','华北','维修',3,true)");
        db.update(
                "insert into equipment values('LH-004','华东钣金','柔性折弯中心','SO-25031','四号车间','2027-08-01'),('LH-005','华东钣金','上下料单元','SO-25042','五号车间','2027-04-01')");
        for (Map<String, Object> row :
                db.queryForList(
                        "select * from equipment where id in ('LH-001','LH-002','LH-003','LH-004','LH-005','XY-001') order by id")) {
            String device = row.get("id").toString(), sale = row.get("sale_no").toString();
            LocalDate bought = LocalDate.of(device.equals("LH-003") ? 2026 : 2025, 3, 12);
            boolean extra = device.equals("LH-004") || device.equals("LH-005");
            if (!extra)
                db.update(
                        "insert into sales_order values(?,?,?,?,?,?)",
                        sale,
                        device.startsWith("XY") ? "XY" : "HD",
                        bought,
                        "HT-" + sale,
                        "保修以验收和合同为准，耗材及额外上门费用需核对报价；退货须技术认定与商务、财务审核。",
                        24);
            db.update(
                    "insert into sales_item values(?,?,?,?,?,?,?)",
                    device,
                    sale,
                    extra ? 2 : 1,
                    device.matches("LH-00[134]") ? "FBC-250" : "AUTO-120",
                    extra ? 165000 : 268000,
                    bought.plusDays(21),
                    bought.plusDays(24));
        }
        long day = 86400000L, now = System.currentTimeMillis();
        for (int i = 1; i <= 3; i++) {
            long at = now - (80 - i * 19) * day;
            String claim = history(i, "LH-001", "维修", at, "已完成", "重复中断，现场排查第 " + i + " 次");
            db.update(
                    "insert into repair_order values(?,?,?,'已完工',?,?,?)",
                    "WO-" + i,
                    claim,
                    i == 2 ? "E02" : "E01",
                    "客户确认现场服务",
                    at,
                    at + day);
            db.update(
                    "insert into repair_result values(?,?,?,?,?,?)",
                    "WO-" + i,
                    "现场复测后恢复，客户要求跟进",
                    i == 2 ? "传感器组件" : "无",
                    2 + i,
                    i == 3 ? 2000 : 0,
                    i != 3);
            db.update(
                    "insert into followup_result values(?,1,?,?,?,?)",
                    claim,
                    i == 3 ? 2 : 4,
                    i == 3 ? "复发" : "已解决",
                    "回访记录已核对",
                    at + 2 * day);
        }
        for (int i = 4; i <= 5; i++) {
            long at = now - (i == 4 ? 45 : 12) * day;
            String claim = history(i, "LH-001", "投诉", at, "已完成", "重复停机后的沟通与处理");
            db.update(
                    "insert into complaint_detail values(?,?,'高',1,?)",
                    claim,
                    i == 4 ? "产品质量" : "售后服务",
                    at + day);
            db.update(
                    "insert into complaint_action values(?,?,'升级',1,'历史复发','service',?)",
                    "CA-" + i,
                    claim,
                    at + 3600000);
        }
        String refund = history(6, "LH-005", "退款", now - 18 * day, "已完成", "合同变更，部分退回服务款");
        db.update("insert into return_request values(?,3200,3200,null,null)", refund);
        int step = 0;
        for (String stage : new String[] {"售后", "技术", "商务", "财务"})
            db.update(
                    "insert into refund_decision values(?,?,?,'通过','历史凭证已核对',?)",
                    refund,
                    stage,
                    "审核-" + stage,
                    now - (17 - step++) * day);
        db.update(
                "insert into refund_transfer values(?,'DEMO-2026-006',3200,'对公转账','finance',?)",
                refund,
                now - 12 * day);
        String exchange = history(7, "LH-004", "换货", now - 30 * day, "已完成", "外观不符合验收约定");
        db.update(
                "insert into return_request values(?,null,null,'SWAP-004',?)",
                exchange,
                now - 26 * day);
        db.update(
                "insert into service_profile select id,null,'上门','一般',null,null from service_case where id not in (select case_id from service_profile)");
        db.update(
                "insert into complaint_detail select id,'费用争议','普通',0,due_at from claim where kind='投诉' and id not in (select claim_id from complaint_detail)");
    }

    /** 生成一张历史服务单，同时记录它何时提交、何时确认完成，供回放历史场景使用。 */
    private String history(
            int i, String device, String kind, long at, String state, String summary) {
        String number = "HIST-00" + i, cid = number + "-" + kind;
        db.update(
                "insert into service_case(id,device,summary,opened,creator,request_id,company,submitted_device) values(?,?,?,?,'client',?,'华东钣金',?)",
                number,
                device,
                summary,
                at,
                number,
                device);
        long end = at + (i == 6 ? 7 : i == 7 ? 4 : 2) * 86400000L;
        db.update(
                "insert into claim values(?,?,?,?,?,1,null,?)",
                cid,
                number,
                kind,
                state,
                "售后组",
                end);
        db.update(
                "insert into case_event(claim_id,action,actor,note,happened,trace) values(?,'提交','client',?,?,'local-history'),(?,'确认','client','已确认处理结果',?,'local-history')",
                cid,
                summary,
                at,
                cid,
                end);
        return cid;
    }
}
