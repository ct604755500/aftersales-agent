package com.aftersales.care.api.observability;

import com.aftersales.care.application.observability.RunQueryService;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 帮助用户查找一次对话处理到了哪一步，以及当前环境启用了哪些外部服务。 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class TraceController {
    private final RunQueryService records;

    /** 列出当前用户最近的对话记录，供页面统计成功率和响应时间。 */
    @GetMapping("/runs")
    public List<Map<String, Object>> runs(@SessionAttribute Actor actor) {
        return records.runs(actor);
    }

    /** 用运行编号查看本次提问经历了哪些步骤、调用了哪些工具。只能查看自己的记录。 */
    @GetMapping("/runs/{run}")
    public List<Map<String, Object>> steps(
            @SessionAttribute Actor actor, @PathVariable String run) {
        return records.steps(actor, run);
    }

    /** 说明当前环境开启了哪些功能。要判断外部服务能否连接，还需实际调用。 */
    @GetMapping("/health")
    public Map<String, Boolean> status() {
        return records.status();
    }
}
