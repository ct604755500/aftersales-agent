package com.aftersales.care.api.conversation;

import com.aftersales.care.application.conversation.ChatRequest;
import com.aftersales.care.application.conversation.ChatResult;
import com.aftersales.care.application.conversation.ConversationService;
import com.aftersales.care.domain.identity.Actor;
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

    /** 通过 SSE 发送进度和最终结果。配置 flux 时还会推送主助手正文增量，最终结果以落库成功的回答为准。 */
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
