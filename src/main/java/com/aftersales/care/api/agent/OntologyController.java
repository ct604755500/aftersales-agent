package com.aftersales.care.api.agent;

import com.aftersales.care.application.ontology.OntologyService;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.ontology.model.OntologyRule;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 工作人员在本体与能力页面维护关系和申请状态。作者、审批人和发布号由服务端确定。 */
@RestController
@RequestMapping("/api/agents/ontology")
@RequiredArgsConstructor
public class OntologyController {
    private final OntologyService service;

    record Draft(
            @NotNull @Min(0) Long baseRevision,
            @NotNull @Min(0) Integer draftRevision,
            @NotNull OntologyRule rule,
            @NotBlank @Size(max = 500) String reason) {}

    record Submission(@NotNull @Min(1) Integer draftRevision) {}

    record Review(
            @NotNull @Min(1) Integer draftRevision,
            @NotNull Boolean approved,
            @NotBlank @Size(max = 500) String opinion) {}

    /** 返回生效的本体和当前岗位可查看的变更记录。 */
    @GetMapping
    public Map<String, Object> view(@SessionAttribute Actor actor) {
        return service.view(actor);
    }

    /** 下载当前已发布的业务本体。文件名包含发布号，浏览器不得跨账号复用下载缓存。 */
    @GetMapping(value = "/{revision}/business.ttl", produces = "text/turtle")
    public ResponseEntity<byte[]> export(@SessionAttribute Actor actor, @PathVariable long revision)
            throws IOException {
        return ResponseEntity.ok()
                .header(
                        "Content-Disposition",
                        "attachment; filename=business-v" + revision + ".ttl")
                .header("Cache-Control", "no-store")
                .body(service.export(actor, revision));
    }

    /** 第一次保存由页面生成请求号，编辑同一草稿时传回修订号。 */
    @PostMapping("/{id}/draft")
    public void save(
            @SessionAttribute Actor actor,
            @PathVariable String id,
            @Valid @RequestBody Draft draft) {
        service.save(
                actor,
                id,
                draft.baseRevision(),
                draft.draftRevision(),
                draft.rule(),
                draft.reason());
    }

    /** 客服或管理员核对修改内容后送审，等待独立审批。 */
    @PostMapping("/{id}/submit")
    public void submit(
            @SessionAttribute Actor actor,
            @PathVariable String id,
            @Valid @RequestBody Submission request) {
        service.submit(actor, id, request.draftRevision());
    }

    /** 技术岗提交审核结论，通过后供后续请求使用。 */
    @PostMapping("/{id}/review")
    public void review(
            @SessionAttribute Actor actor,
            @PathVariable String id,
            @Valid @RequestBody Review request) {
        service.review(actor, id, request.draftRevision(), request.approved(), request.opinion());
    }
}
