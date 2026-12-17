package com.lanhao.care.api.conversation;

import com.lanhao.care.application.conversation.ChatRequest;
import com.lanhao.care.application.conversation.ChatResult;
import com.lanhao.care.application.conversation.ConversationService;
import com.lanhao.care.domain.identity.Actor;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

/** 接收用户问题和选定的助手、模型及密钥编号。对话服务负责校验权限并生成答复。 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ConversationController {
    private final ConversationService service;
    private final ChatStream stream;

    /** 通过 SSE 通知页面当前处理到哪一步。完整答案在最后一次发出，不会逐字推送。 */
    @PostMapping(value = "/chat/stream", produces = "text/event-stream")
    public org.springframework.web.servlet.mvc.method.annotation.SseEmitter stream(
            @SessionAttribute Actor actor, @Valid @RequestBody ChatRequest request) {
        return stream.open(actor, request);
    }

    /** 等助手回答完再一次性返回结果。与分步推送使用同一套权限和计费规则。 */
    @PostMapping("/chat")
    public ChatResult chat(@SessionAttribute Actor actor, @Valid @RequestBody ChatRequest ask) {
        return service.chat(actor, ask);
    }
}
