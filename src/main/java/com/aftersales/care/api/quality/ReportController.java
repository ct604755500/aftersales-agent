package com.aftersales.care.api.quality;

import com.aftersales.care.application.quality.QualityReports;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 供内部人员查看日报，或在补齐数据后重新生成今天的报告。 */
@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class ReportController {
    private final QualityReports reports;

    /** 供内部人员查看已经生成的售后日报。 */
    @GetMapping
    public List<Map<String, Object>> recent(@SessionAttribute Actor actor) {
        return reports.list(actor);
    }

    /** 立即重新生成今天的报告。统计范围与定时任务相同，同一天只保留一份。 */
    @PostMapping
    public void generate(@SessionAttribute Actor actor) {
        reports.generate(actor);
    }
}
