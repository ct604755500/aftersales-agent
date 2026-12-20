package com.aftersales.care.api.agent;

import com.aftersales.care.application.catalog.ReleaseService;
import com.aftersales.care.domain.identity.Actor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** 处理自定义助手的送审和复核。管理员提交草稿，技术岗决定是否发布。 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/releases")
public class ReleaseController {
    private final ReleaseService service;

    /** 审核人是否同意发布这个版本的助手，以及作出该决定的原因。 */
    record Review(@NotNull Boolean approved, @NotBlank @Size(max = 600) String opinion) {}

    /** 管理员把调试和评测通过的草稿送交技术岗审核，此时普通用户还不能使用。 */
    @PostMapping("/{id}/submit")
    public void submit(@SessionAttribute Actor actor, @PathVariable String id) {
        service.submit(actor, id);
    }

    /** 列出等待技术岗审核的助手版本和对应的评测结果。 */
    @GetMapping
    public List<Map<String, Object>> pending(@SessionAttribute Actor actor) {
        return service.queue(actor);
    }

    /** 保存技术岗的审核意见。通过后开放该版本，同一版本只允许审核一次。 */
    @PostMapping("/{id}/review")
    public void decide(
            @SessionAttribute Actor actor,
            @PathVariable String id,
            @RequestBody @Valid Review review) {
        service.decide(actor, id, review.approved(), review.opinion());
    }
}
