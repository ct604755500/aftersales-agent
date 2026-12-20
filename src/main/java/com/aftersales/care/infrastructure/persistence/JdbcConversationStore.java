package com.aftersales.care.infrastructure.persistence;

import static com.aftersales.care.observability.tracing.TraceContext.trace;

import com.aftersales.care.agent.harness.AgentRelease;
import com.aftersales.care.application.conversation.ChatRequest;
import com.aftersales.care.domain.identity.Actor;
import com.aftersales.care.memory.conversation.ConversationStore;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 保存每次提问的执行状态和回答，只把成功完成的问答交给下一轮对话使用。 */
@Repository
@RequiredArgsConstructor
public class JdbcConversationStore implements ConversationStore {
    private final JdbcTemplate db;

    /** 按时间从近到远取出该用户在这段会话中最近六轮成功的问答。保留设备和版本编号，方便后续筛选。 */
    @Override
    public List<Map<String, Object>> history(Actor actor, String session) {
        return db.queryForList(
                "select question,answer,device,release_id from conversation_turn where session_id=? and owner_name=? and status='OK' order by created desc limit 6",
                session,
                actor.name());
    }

    /** 开始回答时记录问题、会话、助手版本和追踪号，标记为正在处理。 */
    @Override
    public void begin(
            String run,
            Actor actor,
            ChatRequest ask,
            AgentRelease release,
            String intent,
            String device,
            long start) {
        db.update(
                "insert into conversation_turn(id,owner_name,session_id,agent,question,intent,device,created,trace,status,release_id) values(?,?,?,?,?,?,?,?,?,'RUNNING',?)",
                run,
                actor.name(),
                ask.session(),
                release.code(),
                ask.content(),
                intent,
                device,
                start,
                trace(),
                release.id());
    }

    /** 保存回答和总用时。后续对话只会引用成功完成的问答。 */
    @Override
    public void success(String run, String answer, long duration) {
        db.update(
                "update conversation_turn set status='OK',answer=?,duration_ms=? where id=?",
                answer,
                duration,
                run);
    }

    /** 记录本次失败和已用时间，避免下一轮对话引用没有生成完的答案。 */
    @Override
    public void failed(String run, long start) {
        db.update(
                "update conversation_turn set status='FAILED',duration_ms=? where id=?",
                System.currentTimeMillis() - start,
                run);
    }

    /** 单实例重启时，把仍显示为运行中的旧对话标为中断。多实例共用数据库时需要先区分记录属于哪台机器。 */
    @Override
    public void recover() {
        db.update("update conversation_turn set status='INTERRUPTED' where status='RUNNING'");
    }
}
