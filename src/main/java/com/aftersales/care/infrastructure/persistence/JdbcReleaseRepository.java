package com.aftersales.care.infrastructure.persistence;

import static com.aftersales.care.domain.shared.Identifiers.id;

import com.aftersales.care.agent.harness.AgentRelease;
import com.aftersales.care.application.catalog.ReleaseRepository;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 按版本保存助手设置。创建新版本时旧会话仍能读取原来的指令和技能。 */
@Repository
@RequiredArgsConstructor
public class JdbcReleaseRepository implements ReleaseRepository {
    private final JdbcTemplate db;

    /** 按角色筛选助手版本。客户看不到内部助手，只有管理员能看到草稿和审核意见。 */
    @Override
    public List<Map<String, Object>> visible(Actor actor) {
        return db.queryForList(
                "select a.id,a.code,a.revision,a.title,a.created,a.draft,a.knowledge,a.model_policy,r.outcome,case when ? then r.opinion end as opinion from agent_release a left join release_review r on a.id=r.release_id where (? or (code<>'insights' and knowledge='NONE')) and (not draft or ?) order by a.created desc,a.revision desc",
                actor.role().equals("admin"),
                actor.staff(),
                actor.role().equals("admin"));
    }

    /** 读取指定版本当时保存的指令和技能。即使存在新版本，也不会自动替换旧会话的配置。 */
    @Override
    public Optional<AgentRelease> find(String id) {
        return db
                .query(
                        "select * from agent_release where id=?",
                        (r, i) ->
                                new AgentRelease(
                                        r.getString("id"),
                                        r.getString("code"),
                                        r.getInt("revision"),
                                        r.getString("title"),
                                        r.getString("prompt"),
                                        r.getString("skill"),
                                        r.getString("knowledge"),
                                        r.getString("model_policy"),
                                        r.getBoolean("retain_context"),
                                        r.getBoolean("compact"),
                                        r.getBoolean("knowledge_tool"),
                                        r.getBoolean("draft")),
                        id)
                .stream()
                .findFirst();
    }

    /** 读取内置助手的最新版本，保留其已有的使用限制。 */
    @Override
    public Optional<AgentRelease> latest(String code) {
        return db
                .queryForList(
                        "select id from agent_release where code=? order by revision desc limit 1",
                        String.class,
                        code)
                .stream()
                .findFirst()
                .flatMap(this::find);
    }

    /** 找出这个助手目前最大的版本号并加一。第一次创建时从 1 开始。 */
    @Override
    public int nextRevision(String code) {
        return db.queryForObject(
                "select coalesce(max(revision),0)+1 from agent_release where code=?",
                Integer.class,
                code);
    }

    /** 把同一版本的提示词、技能和运行设置一起保存，旧会话继续引用原来的版本。 */
    @Override
    public void save(AgentRelease r) {
        db.update(
                "insert into agent_release(id,code,revision,title,prompt,skill,created,knowledge,model_policy,retain_context,compact,knowledge_tool,draft) values(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                r.id(),
                r.code(),
                r.revision(),
                r.title(),
                r.prompt(),
                r.skill(),
                System.currentTimeMillis(),
                r.knowledge(),
                r.modelPolicy(),
                r.retainContext(),
                r.compact(),
                r.knowledgeTool(),
                r.draft());
    }
}
