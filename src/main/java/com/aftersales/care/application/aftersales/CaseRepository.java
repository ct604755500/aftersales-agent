package com.aftersales.care.application.aftersales;

import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Optional;

/** 保存整张服务单和其中的各项申请，区分重复提交与真正的新申请。 */
public interface CaseRepository {
    /** 用账号和请求号查找上一次提交。内容相同就返回原单号，内容不同则要求换用新的请求号。 */
    Optional<String> replay(Actor a, OpenCase order);

    /** 保存服务单，另记客户首次提交时选了哪台设备。客户可以稍后再补订单。 */
    void insert(String number, OpenCase order, Actor a, long now, String company);

    /** 查出同一设备上可能重复的申请。申请退款时也要查换货记录，反之亦然。 */
    List<String> previous(String device, String kind);

    /** 为一项申请记录初始状态、负责部门和首次处理的截止时间。 */
    void insertClaim(String cid, String number, String kind, String owner, long now, long deadline);
}
