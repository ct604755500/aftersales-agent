package com.aftersales.care.api.workflow;

import com.aftersales.care.application.aftersales.ServiceDeadlines;
import com.aftersales.care.domain.aftersales.ResponsePolicy;
import com.aftersales.care.domain.identity.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** 供主管设置多久未接单要提醒、什么时候算超时、哪些日期不计时。 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/jobs/policy")
public class ResponseController {
    private final ServiceDeadlines deadlines;

    /** 读取当前的响应时限和工作日历，供主管调整。 */
    @GetMapping
    public ResponsePolicy current(@SessionAttribute Actor actor) {
        return deadlines.read(actor);
    }

    /** 核对主管身份和配置版本，再保存后续任务使用的新时限。 */
    @PostMapping
    public void save(@SessionAttribute Actor actor, @RequestBody ResponsePolicy rule) {
        deadlines.save(actor, rule);
    }
}
