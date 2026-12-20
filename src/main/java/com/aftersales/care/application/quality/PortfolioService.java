package com.aftersales.care.application.quality;

import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.domain.quality.PortfolioCount;
import java.time.LocalDate;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 整理各类售后申请的当前进度和近期变化，供内部运营助手回答统计问题。 */
@Service
@RequiredArgsConstructor
public class PortfolioService {
    private final QualityReports reports;
    private final PortfolioRepository repository;

    /** 给内部运营助手提供当前申请分布和不同时段的统计结果，不包含客户的原话。 */
    public String summary(Actor actor) {
        actor.requireStaff();
        return "当前事项分布（按子申请统计）\n"
                + repository.totals().stream()
                        .map(PortfolioCount::display)
                        .collect(Collectors.joining("\n"))
                + "\n"
                + reports.summary(LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")));
    }
}
