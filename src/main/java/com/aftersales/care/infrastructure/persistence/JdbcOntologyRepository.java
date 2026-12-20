package com.aftersales.care.infrastructure.persistence;

import static com.aftersales.care.domain.shared.BusinessRules.check;

import com.aftersales.care.application.ontology.OntologyRepository;
import com.aftersales.care.ontology.model.OntologyRule;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 在同一个数据库事务中保存本体审核结果和发布序号。关系字段只作为数据保存。 */
@Repository
@RequiredArgsConstructor
public class JdbcOntologyRepository implements OntologyRepository {
    private final JdbcTemplate db;
    private final ObjectMapper mapper;

    /** 一次读取发布号和各项最新的已发布内容。空库返回版本零，使用随包发布的定义。 */
    public Published published() {
        return db.query(
                """
                select h.revision, c.proposed_json from ontology_head h
                left join ontology_change c on c.status='PUBLISHED' and c.published_revision<=h.revision
                and not exists (select 1 from ontology_change n where n.category=c.category
                    and n.item_key=c.item_key and n.published_revision>c.published_revision
                    and n.published_revision<=h.revision)
                where h.singleton=1
                """,
                rows -> {
                    if (!rows.next()) throw new IllegalStateException("本体发布号缺失");
                    long version = rows.getLong("revision");
                    List<OntologyRule> rules = new ArrayList<>();
                    do {
                        String json = rows.getString("proposed_json");
                        if (json != null) rules.add(read(json));
                    } while (rows.next());
                    return new Published(version, List.copyOf(rules));
                });
    }

    /** 本人可查看自己的草稿和审核结果，技术岗可查看待审和已处理记录。 */
    public List<Change> history(String user, boolean reviewer) {
        return db.query(
                """
                select * from ontology_change where author=? or (? and status<>'DRAFT')
                or status='PUBLISHED' order by case status when 'PENDING' then 0 when 'DRAFT' then 1 else 2 end,
                created desc,id
                """,
                this::change,
                user,
                reviewer);
    }

    /** 写入前锁住唯一的发布序号行，数据库提交后自动释放。 */
    public long lockRevision() {
        return db.queryForObject(
                "select revision from ontology_head where singleton=1 for update", Long.class);
    }

    /** 在持有发布锁时按编号读取一条变更。 */
    public Optional<Change> find(String id) {
        return db.query("select * from ontology_change where id=?", this::change, id).stream()
                .findFirst();
    }

    /** 请求号也是草稿主键，首次写入保留作者和原值。 */
    public void insert(Change draft) {
        db.update(
                """
                insert into ontology_change(id,base_revision,draft_revision,category,item_key,before_json,
                    proposed_json,reason,author,created,status) values(?,?,1,?,?,?,?,?,?,?,'DRAFT')
                """,
                draft.id(),
                draft.baseRevision(),
                draft.proposed().category(),
                draft.proposed().key(),
                write(draft.before()),
                write(draft.proposed()),
                draft.reason(),
                draft.author(),
                draft.created());
    }

    /** 保存草稿时再次检查作者和修订号，防止旧窗口覆盖新内容。 */
    public boolean revise(Change draft, int expected) {
        return db.update(
                        """
                update ontology_change set proposed_json=?,reason=?,draft_revision=draft_revision+1
                where id=? and author=? and status='DRAFT' and draft_revision=?
                """,
                        write(draft.proposed()),
                        draft.reason(),
                        draft.id(),
                        draft.author(),
                        expected)
                == 1;
    }

    /** 送审后冻结草稿内容，审核人核对的版本必须和提交时一致。 */
    public boolean submit(String id, String author, int expected) {
        return db.update(
                        """
                update ontology_change set status='PENDING',submitted=?
                where id=? and author=? and status='DRAFT' and draft_revision=?
                """,
                        System.currentTimeMillis(),
                        id,
                        author,
                        expected)
                == 1;
    }

    /** 审核通过时给本次变更分配唯一发布号。驳回仅记录审核结论。 */
    public void decide(
            Change change, String reviewer, String opinion, boolean approved, long revision) {
        check(
                db.update(
                                """
                update ontology_change set status=?,reviewer=?,opinion=?,decided=?,published_revision=?
                where id=? and status='PENDING' and author<>? and draft_revision=?
                """,
                                approved ? "PUBLISHED" : "REJECTED",
                                reviewer,
                                opinion,
                                System.currentTimeMillis(),
                                approved ? revision + 1 : null,
                                change.id(),
                                reviewer,
                                change.draftRevision())
                        == 1,
                "已处理或不可审核");
        if (approved)
            check(
                    db.update(
                                    "update ontology_head set revision=revision+1 where singleton=1 and revision=?",
                                    revision)
                            == 1,
                    "发布版本已变化，请刷新");
    }

    /** 把提交前后的定义和审批记录还原成一次变更，未审批时审核信息留空。 */
    private Change change(ResultSet row, int index) throws SQLException {
        return new Change(
                row.getString("id"),
                row.getLong("base_revision"),
                row.getInt("draft_revision"),
                read(row.getString("before_json")),
                read(row.getString("proposed_json")),
                row.getString("reason"),
                row.getString("author"),
                row.getLong("created"),
                row.getString("status"),
                row.getObject("submitted", Long.class),
                row.getString("reviewer"),
                row.getString("opinion"),
                row.getObject("decided", Long.class),
                row.getObject("published_revision", Long.class));
    }

    /** 缺少原值表示新增条目。已保存的数据无法解析时中止操作，避免按空配置发布。 */
    private OntologyRule read(String json) {
        if (json == null) return null;
        try {
            return mapper.readValue(json, OntologyRule.class);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("本体版本读取失败", error);
        }
    }

    /** 按固定类型序列化定义，任一项失败时回滚写入。 */
    private String write(OntologyRule rule) {
        if (rule == null) return null;
        try {
            return mapper.writeValueAsString(rule);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("本体版本保存失败", error);
        }
    }
}
