package com.aftersales.care.infrastructure.persistence;

import com.aftersales.care.application.aftersales.CaseService;
import com.aftersales.care.application.aftersales.OpenCase;
import com.aftersales.care.application.complaint.ClaimAction;
import com.aftersales.care.application.complaint.ClaimService;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 为首次启动的本地工作台准备两家企业的设备和几项正在办理的售后申请。 */
@Component
@org.springframework.core.annotation.Order(10)
@ConditionalOnProperty(name = "care.seed", havingValue = "true")
@RequiredArgsConstructor
public class SampleData implements ApplicationRunner {
    private final JdbcTemplate db;
    private final CaseService cases;
    private final ClaimService claims;

    /** 仅在启用示例数据且设备表为空时，添加两家企业的设备，并通过正常提单流程创建售后申请。 */
    @Transactional
    public void run(ApplicationArguments args) {
        if (db.queryForObject("select count(*) from equipment", Integer.class) > 0) return;
        db.update(
"""
insert into equipment values
('LH-001','华东钣金','柔性折弯中心','SO-25031','一号车间','2027-08-01'),
('LH-002','华东钣金','自动上下料设备','SO-25042','二号车间','2026-09-12'),
('LH-003','华东钣金','柔性折弯中心','SO-26081','三号车间','2028-02-16'),
('XY-001','新远制造','智能加工设备','SO-26044','装配车间','2027-11-09')
""");
        Actor client = new Actor("client", "华东钣金", "customer");
        String first =
                cases.open(
                        client,
                        new OpenCase(
                                "LH-001",
                                "生产中途设备多次中断，希望安排技术人员到场排查。",
                                List.of("维修"),
                                "sample-0001"));
        claims.act(
                new Actor("service", "售后服务中心", "staff"),
                first + "-维修",
                new ClaimAction("受理", "已联系车间，等待确认到场时间", 0));
        cases.open(
                client,
                new OpenCase(
                        "LH-002", "上次服务账单与报价不符，请核对收费项目并回复。", List.of("投诉", "费用复核"), "sample-0002"));
    }
}
