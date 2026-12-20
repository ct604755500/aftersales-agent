package com.aftersales.care.api.model;

import com.aftersales.care.application.model.KeyForm;
import com.aftersales.care.application.model.ModelForm;
import com.aftersales.care.application.model.ModelService;
import com.aftersales.care.domain.identity.Actor;
import jakarta.validation.Valid;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 分别管理模型和密钥。保存后只能查看密钥名称、适用范围和状态，无法从列表取回密钥。 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ModelController {
    private final ModelService models;

    /** 列出当前用户配置的模型、可选供应商及密钥的基本信息。 */
    @GetMapping("/models")
    public Map<String, Object> list(@SessionAttribute Actor actor) {
        return models.list(actor);
    }

    /** 添加个人模型，记录单价和累计用量上限。只能选择管理员允许的供应商。 */
    @PostMapping("/models")
    public void create(@SessionAttribute Actor actor, @RequestBody @Valid ModelForm m) {
        models.create(actor, m);
    }

    /** 将用户输入的密钥交给服务层加密保存，响应中不返回密钥。 */
    @PostMapping("/keys")
    public void save(@SessionAttribute Actor actor, @RequestBody @Valid KeyForm key) {
        models.save(actor, key);
    }

    /** 停用自己的密钥，保留以前的调用和费用记录。 */
    @PostMapping("/keys/{key}/disable")
    public void disable(@SessionAttribute Actor actor, @PathVariable String key) {
        models.disable(actor, key);
    }

    /** 供主管查看平台承担的费用及各版本的评测结果。个人付费的调用不参与平台费用排行。 */
    @GetMapping("/billing/overview")
    public Map<String, Object> overview(@SessionAttribute Actor actor) {
        return models.overview(actor);
    }

    /** 列出平台尚未核对的模型调用，方便财务逐条比对供应商账单。 */
    @GetMapping("/billing")
    public java.util.List<Map<String, Object>> pending(@SessionAttribute Actor actor) {
        return models.pending(actor);
    }

    /** 记录财务核对后的金额和账单号。此操作不会扣款。 */
    @PostMapping("/billing/{id}")
    public void settle(
            @SessionAttribute Actor actor,
            @PathVariable String id,
            @RequestBody @Valid com.aftersales.care.application.model.Settlement entry) {
        models.settle(actor, id, entry);
    }

    /** 查看自己的模型调用、Token 用量和费用。 */
    @GetMapping("/usage")
    public Map<String, Object> usage(@SessionAttribute Actor actor) {
        return models.usage(actor);
    }
}
