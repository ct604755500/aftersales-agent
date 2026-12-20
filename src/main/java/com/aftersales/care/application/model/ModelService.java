package com.aftersales.care.application.model;

import static com.aftersales.care.domain.shared.BusinessRules.check;
import static com.aftersales.care.domain.shared.Identifiers.id;

import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.observability.metrics.UsageLedger;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 管理个人模型、密钥和用量。平台汇总与财务对账分别按岗位授权。 */
@Service
@RequiredArgsConstructor
public class ModelService {
    private final ModelRepository repository;
    private final UsageLedger ledger;
    private final CredentialCipher cipher;
    private final ModelSettings settings;

    /** 为模型选择页面提供可选供应商、个人模型、密钥名称和可用状态。 */
    public Map<String, Object> list(Actor actor) {
        return Map.of(
                "hosts",
                settings.hosts(),
                "models",
                repository.profiles(actor),
                "keys",
                repository.credentials(actor),
                "vault",
                cipher.available(),
                "defaultModel",
                settings.systemModel());
    }

    /** 确认服务地址在允许的范围内，再为新模型单独保存价格和额度，避免影响旧账单。 */
    public void create(Actor actor, ModelForm m) {
        check(settings.hosts().contains(m.host()), "模型地址不允许");
        repository.create(actor, m);
    }

    /** 给密钥分配编号，再结合账号、编号和供应商地址加密。数据库只保存密文。 */
    public void save(Actor actor, KeyForm key) {
        check(settings.hosts().contains(key.host()) && key.key().matches("[!-~]+"), "供应商或密钥格式不正确");
        check(
                key.expiresAt() == null || key.expiresAt() > System.currentTimeMillis(),
                "有效期须晚于当前时间");
        String ref = id();
        repository.save(
                ref,
                actor,
                key.label(),
                key.host(),
                cipher.encrypt(actor.name() + ref + key.host(), key.key()),
                key.modelRef(),
                key.expiresAt());
    }

    /** 仅允许用户停用自己的密钥。对于不存在或不属于本人的编号，统一提示不可用。 */
    public void disable(Actor actor, String key) {
        check(repository.disable(actor, key), "凭据不可用");
    }

    /** 供主管查看平台承担的费用，以及各助手版本的评测成绩和平均费用。 */
    public Map<String, Object> overview(Actor actor) {
        actor.requireAdmin();
        return ledger.overview();
    }

    /** 供财务核对平台尚未结算的模型调用，不返回用户问题或密钥。 */
    public java.util.List<Map<String, Object>> pending(Actor actor) {
        check("finance".equals(actor.role()), "仅财务可核账");
        return ledger.pending();
    }

    /** 登记平台调用的实际账单金额。个人支付的调用和已经确认的账单不能再次登记。 */
    public void settle(Actor actor, String id, Settlement entry) {
        check("finance".equals(actor.role()), "仅财务可核账");
        check(ledger.settle(id, entry.amount(), entry.reference(), actor.name()), "该请求不可对账或已经确认");
    }

    /** 汇总当前用户的实际模型调用。一轮对话可能需要多次调用，每次分别计费。 */
    public Map<String, Object> usage(Actor actor) {
        return ledger.usage(actor);
    }
}
