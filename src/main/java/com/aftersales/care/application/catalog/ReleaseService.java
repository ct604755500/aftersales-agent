package com.aftersales.care.application.catalog;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.domain.identity.Actor;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 检查草稿有没有调试和评测通过，再由另一位有权限的人员决定是否正式开放。 */
@Service
@RequiredArgsConstructor
public class ReleaseService {
    private final ReleaseReviews reviews;

    /** 提交审核时记下所依据的评测记录。审核通过前，普通用户仍不能使用这个版本。 */
    @Transactional
    public void submit(Actor actor, String id) {
        actor.requireAdmin();
        check(
                reviews.submit(id, actor.name()),
                "需独立调试且最近一次同版本评测通过。启用知识工具时评测必须指定 knowledge_lookup。每个版本只能送审一次。");
    }

    /** 技术岗查看待审版本、配置和测试结果。清单中不包含评测对话或密钥。 */
    public List<Map<String, Object>> queue(Actor actor) {
        check("technical".equals(actor.role()), "仅技术岗可审核版本");
        return reviews.queue();
    }

    /** 只允许技术岗审核他人提交的版本。驳回后如需修改，必须新建版本再送审。 */
    @Transactional
    public void decide(Actor actor, String id, boolean approved, String opinion) {
        check("technical".equals(actor.role()), "仅技术岗可审核版本");
        check(reviews.decide(id, actor.name(), approved, opinion), "版本已处理或不可审核");
    }
}
