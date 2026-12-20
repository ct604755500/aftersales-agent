package com.aftersales.care.application.complaint;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.application.aftersales.*;
import com.aftersales.care.domain.complaint.*;
import com.aftersales.care.domain.complaint.ClaimTransition;
import com.aftersales.care.domain.identity.Actor;
import java.util.*;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 送审前核对退款资料和金额，审核时根据已经完成的步骤确定下一位审批人。 */
@Service
@RequiredArgsConstructor
public class RefundService {
    private final FulfilmentStore store;
    private final EvidenceService evidence;

    /** 送审时重新检查材料和可退金额，防止用户打开页面后资料又发生变化。 */
    public void submit(Actor actor, Claim claim, ClaimAction action) {
        List<?> missing = (List<?>) evidence.preflight(actor, claim.id()).get("missing");
        check(missing.isEmpty(), "请先补齐退款材料 " + missing);
        store.requestAmount(claim.id(), action.amount());
    }

    /** 按已完成的审批顺序确定这次该谁审核，同时保存意见。财务通过后还要单独核对到账情况。 */
    public ClaimTransition review(
            Actor actor, Claim claim, ClaimAction action, String requester, long due, long now) {
        check("待审批".equals(claim.state()), "当前不能本地审批");
        int index = ((List<?>) store.detail(claim.id()).get("reviews")).size();
        ClaimTransition next =
                RefundReview.review(actor, requester, index, "批准".equals(action.action()), due);
        store.decide(claim.id(), RefundReview.stage(index), actor, action, now);
        return next;
    }
}
