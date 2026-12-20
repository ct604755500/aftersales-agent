package com.aftersales.care.api.complaint;

import com.aftersales.care.application.aftersales.CaseService;
import com.aftersales.care.application.aftersales.OpenCase;
import com.aftersales.care.application.complaint.ClaimAction;
import com.aftersales.care.application.complaint.ClaimService;
import com.aftersales.care.application.complaint.ClaimView;
import com.aftersales.care.application.complaint.EventView;
import com.aftersales.care.domain.identity.Actor;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 受理售后申请并办理其中的每一项诉求。以登录身份确定客户所属企业和办理权限。 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ClaimController {
    private final CaseService cases;
    private final ClaimService claims;

    /** 列出当前用户能查看的申请。同一服务单上的维修和退款分别显示进度。 */
    @GetMapping("/claims")
    public List<ClaimView> list(@SessionAttribute Actor actor) {
        return claims.list(actor);
    }

    /** 按发生顺序查看一项申请从提交到现在的处理记录。 */
    @GetMapping("/claims/{id}")
    public List<EventView> history(@SessionAttribute Actor actor, @PathVariable String id) {
        return claims.history(actor, id);
    }

    /** 将客户确认的多项诉求建成一张服务单。重复提交相同请求时返回原单号。 */
    @PostMapping("/cases")
    public CaseReceipt create(@SessionAttribute Actor actor, @Valid @RequestBody OpenCase order) {
        return new CaseReceipt(cases.open(actor, order));
    }

    /** 办理其中一项申请。提交时带上页面读取的版本号，防止覆盖其他人刚完成的操作。 */
    @PostMapping("/claims/{id}")
    public void act(
            @SessionAttribute Actor actor,
            @PathVariable String id,
            @Valid @RequestBody ClaimAction action) {
        claims.act(actor, id, action);
    }
}
