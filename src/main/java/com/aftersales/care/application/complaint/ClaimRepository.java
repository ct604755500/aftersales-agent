package com.aftersales.care.application.complaint;

import com.aftersales.care.domain.complaint.Claim;
import com.aftersales.care.domain.complaint.ClaimTransition;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Optional;

/** 查询和更新单项申请，提供判断是否重复催办、是否允许重开和谁能审批所需的记录。 */
public interface ClaimRepository {
    /** 列出当前用户能查看的申请和关联订单，包括还没确认设备的申请。 */
    List<ClaimView> list(Actor a);

    /** 按时间查看一项申请从提交到现在经历的操作。 */
    List<EventView> history(Actor a, String claim);

    /** 办理前检查用户权限并锁定申请。记录不存在或用户无权查看时都返回空结果。 */
    Optional<Claim> lock(Actor actor, String id);

    /** 检查指定时间之后是否已经催办过，防止短时间内重复催办。 */
    boolean remindedSince(String cid, long since);

    /** 找出上一次送审或升级的发起人，防止同一人审批自己提交的申请。 */
    String reviewRequester(String cid);

    /** 重新打开申请前，检查这台设备是否已有其他同类申请尚未办完。 */
    boolean hasOtherOpenClaim(Claim claim);

    /** 按原版本号更新状态、负责人和期限。其他人已修改时拒绝保存。 */
    void update(Claim claim, ClaimTransition change, long now);

    /** 按用户有权查看的设备整理售后摘要，供助手查询。 */
    List<String> snapshot(Actor actor, String device);
}
