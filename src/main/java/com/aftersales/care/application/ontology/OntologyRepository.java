package com.aftersales.care.application.ontology;

import com.aftersales.care.ontology.model.OntologyRule;
import java.util.List;
import java.util.Optional;

/** 按批准顺序读取生效的本体配置，并保存每次修改的前后值和审核意见。 */
public interface OntologyRepository {
    /** 单次查询读取每个对象最后一次通过的定义和当前发布号，避免同一轮混用两个版本。 */
    Published published();

    /** 同一发布版本中被业务人员改动过的关系和状态。其余定义继续使用应用自带的本体。 */
    record Published(long revision, List<OntologyRule> rules) {}

    /** 一条草稿及其送审记录。发布号只在审核通过后产生。 */
    record Change(
            String id,
            long baseRevision,
            int draftRevision,
            OntologyRule before,
            OntologyRule proposed,
            String reason,
            String author,
            long created,
            String status,
            Long submitted,
            String reviewer,
            String opinion,
            Long decided,
            Long publishedRevision) {}

    /** 读取待审、历史及本人未送审的草稿，技术岗可以查看全部已送审记录。 */
    List<Change> history(String user, boolean reviewer);

    /** 在写事务内锁定发布号，串行检查并发提交和发布。 */
    long lockRevision();

    /** 按请求号读取草稿，校验作者、内容和版本后才能继续写入。 */
    Optional<Change> find(String id);

    /** 新建草稿时保留本次编辑前的值，重试由调用方按请求号比对。 */
    void insert(Change draft);

    /** 只修改本人仍未送审、且版本匹配的草稿。 */
    boolean revise(Change draft, int expected);

    /** 仅将本人刚核对的草稿送审一次。 */
    boolean submit(String id, String author, int expected);

    /** 记录独立审核人的意见。发布时同步推进版本号，任一步失败回滚整个事务。 */
    void decide(Change change, String reviewer, String opinion, boolean approved, long revision);
}
