package com.aftersales.care.application.aftersales;

import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 管理申请关联的订单、附件和归档审核记录，提供办理动态所需的数据。 */
public interface ServiceEvidenceRepository {
    /** 核对新申请引用的原事项是否属于同一企业和设备。 */
    boolean linkable(String cid, String company, String device);

    /** 补订单前锁定同一服务单上的所有申请，逐项检查是否重复。 */
    List<String> siblings(String caseId);

    /** 只给本企业尚未选设备的服务单补订单。补完后，原来打开的办理页面需要刷新。 */
    boolean link(String caseId, String company, String device);

    /** 列出这项申请上传过哪些材料，查看清单时无需读取文件内容。 */
    List<Map<String, Object>> documents(String cid);

    /** 检查附件归属，只有当前用户有权下载才返回文件内容。 */
    Optional<EvidenceFile> read(Actor actor, String id);

    /** 保存申请附件和上传人，同时记录文件内容的摘要，便于发现重复上传。 */
    void attach(Actor actor, String cid, String category, EvidenceFile file, String hash);

    /** 对照用户可以查看的订单和维修历史，给材料预审提供依据。 */
    Optional<Map<String, Object>> details(Actor actor, String cid);

    /** 客户确认办结后，把本次确认的申请版本放入待归档列表。 */
    void queueReview(String cid, int revision, long now);

    /** 申请重新打开后，撤销原来的归档请求，避免把仍在处理的问题当成结案案例。 */
    void cancelReview(String cid, long now);

    /** 列出等待归档审核的记录。调用方要先确认用户是内部人员。 */
    List<Map<String, Object>> reviews();

    /** 仅当申请版本没有变化且仍在等待审核时保存审核结果，返回是否保存成功。 */
    boolean mark(String cid, String actor, String status, int revision);

    /** 把用户能看到的处理记录和每项申请的最新状态一起返回。 */
    List<Map<String, Object>> progress(Actor actor);
}
