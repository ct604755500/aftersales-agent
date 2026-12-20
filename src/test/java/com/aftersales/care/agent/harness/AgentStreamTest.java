package com.aftersales.care.agent.harness;

import static org.junit.jupiter.api.Assertions.*;

import io.agentscope.core.event.*;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.UserMessage;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

class AgentStreamTest {
    @Test
    void forwardsOnlyParentTextAndUsesAuthoritativeResult() {
        List<String> preview = new ArrayList<>();
        Msg finalMessage = new UserMessage("最终结论");
        Flux<AgentEvent> events =
                Flux.just(
                        new ModelCallStartEvent("one"),
                        new TextBlockDeltaEvent("one", "x", "查询中"),
                        new ThinkingBlockDeltaEvent("one", "y", "内部思考"),
                        new TextBlockDeltaEvent("child", "z", "子助手内容").withSource("care/reviewer"),
                        new AgentResultEvent(new UserMessage("子回答")).withSource("care/reviewer"),
                        new ModelCallStartEvent("two"),
                        new TextBlockDeltaEvent("two", "x", "最终"),
                        new TextBlockDeltaEvent("two", "x", "结论"),
                        new AgentResultEvent(finalMessage));
        assertSame(finalMessage, AgentEngine.streamReply(events, preview::add));
        assertEquals(List.of("", "查询中", "", "最终", "结论"), preview);
    }

    @Test
    void cannotCommitPartialOrDuplicateFinalResults() {
        AgentEvent token = new TextBlockDeltaEvent("reply", "text", "未完成");
        assertThrows(
                NoSuchElementException.class,
                () -> AgentEngine.streamReply(Flux.just(token), s -> {}));
        AgentEvent done = new AgentResultEvent(new UserMessage("已完成"));
        assertThrows(
                IndexOutOfBoundsException.class,
                () -> AgentEngine.streamReply(Flux.just(done, done), s -> {}));
        assertThrows(
                IllegalStateException.class,
                () ->
                        AgentEngine.streamReply(
                                Flux.concat(
                                        Flux.just(token),
                                        Flux.error(new IllegalStateException("模型中断"))),
                                s -> {}));
    }
}
