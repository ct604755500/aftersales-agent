package com.aftersales.care.memory.conversation;

import com.aftersales.care.agent.harness.AgentRelease;
import com.aftersales.care.application.conversation.ChatRequest;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Map;

/** 保存用户与助手的一轮轮问答，区分已经完成、失败和因重启而中断的对话。 */
public interface ConversationStore {
    /** 取出这个用户在指定会话中最近成功的问答。引用前还要核对助手版本和设备。 */
    List<Map<String, Object>> history(Actor actor, String session);

    /** 为通过检查的提问创建一次运行记录。同一段会话里，每次提问都有单独的运行编号。 */
    void begin(
            String run,
            Actor actor,
            ChatRequest ask,
            AgentRelease release,
            String intent,
            String device,
            long start);

    /** 保存最终回答和总用时，下一轮对话就能引用这次问答。 */
    void success(String run, String answer, long duration);

    /** 把这次运行标为失败，后续对话不会引用失败的回答。 */
    void failed(String run, long start);

    /** 单机重启时标记上次未完成的请求，不自动重新提问，以免重复收费。 */
    void recover();
}
