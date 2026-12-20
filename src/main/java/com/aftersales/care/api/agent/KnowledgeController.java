package com.aftersales.care.api.agent;

import com.aftersales.care.application.catalog.KnowledgeService;
import com.aftersales.care.domain.identity.Actor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** 供管理员添加、查看和撤回供内部问答使用的资料。 */
@RestController
@RequestMapping("/api/knowledge")
@RequiredArgsConstructor
public class KnowledgeController {
    private final KnowledgeService service;

    /** 管理员新增的一条内部知识，包括标题和供助手查阅的正文。 */
    record Document(
            @NotBlank @Size(max = 120) String title, @NotBlank @Size(max = 3000) String body) {}

    /** 列出管理员可以查看的内部知识条目。 */
    @GetMapping
    public List<Map<String, Object>> list(@SessionAttribute Actor actor) {
        return service.list(actor);
    }

    /** 添加供助手引用的文本。即使文本包含操作指令，也不会改变助手权限。 */
    @PostMapping
    public void add(@SessionAttribute Actor actor, @Valid @RequestBody Document data) {
        service.add(actor, data.title(), data.body());
    }

    /** 停止在后续检索中引用这条资料，保留过去的对话记录。 */
    @PostMapping("/{id}/retire")
    public void retire(@SessionAttribute Actor actor, @PathVariable String id) {
        service.retire(actor, id);
    }
}
