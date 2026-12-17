package com.lanhao.care.api.agent;

import com.lanhao.care.agent.harness.AgentRelease;
import com.lanhao.care.application.catalog.AgentCatalog;
import com.lanhao.care.application.catalog.AgentDefinition;
import com.lanhao.care.domain.identity.Actor;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 管理助手版本。修改提示词不会自动获得新的工具权限。 */
@RestController
@RequestMapping("/api/agents")
@RequiredArgsConstructor
public class AgentController {
    private final AgentCatalog catalog;
    private final com.lanhao.care.ontology.mapping.BusinessGraph graph;

    /** 供内部人员查看系统能识别哪些业务对象、需要哪些资料、可以执行哪些操作。 */
    @GetMapping("/ontology")
    public Map<String, Object> ontology(@SessionAttribute Actor actor) {
        actor.requireStaff();
        return graph.describe();
    }

    /** 列出当前用户能选择的助手版本。客户看不到内部运营助手和未发布的草稿。 */
    @GetMapping
    public List<Map<String, Object>> list(@SessionAttribute Actor actor) {
        return catalog.agents(actor);
    }

    /** 查看指定版本的配置，包括当时保存的提示词和技能说明。 */
    @GetMapping("/{id}")
    public AgentRelease get(@SessionAttribute Actor actor, @PathVariable String id) {
        return catalog.load(actor, id);
    }

    /** 管理员保存一个新草稿。相同标识会新增版本，原版本保持不变。 */
    @PostMapping
    public void publish(
            @SessionAttribute Actor actor, @Valid @RequestBody AgentDefinition request) {
        catalog.publish(actor, request);
    }
}
