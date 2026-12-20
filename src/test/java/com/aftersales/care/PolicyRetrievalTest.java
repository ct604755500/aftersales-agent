package com.aftersales.care;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.aftersales.care.memory.longterm.LongTermMemory;
import com.aftersales.care.memory.retrieval.EvidenceRetriever;
import com.aftersales.care.observability.tracing.RunTrace;
import com.aftersales.care.ontology.mapping.IntentVocabulary;
import com.aftersales.care.ontology.model.IntentPlan;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class PolicyRetrievalTest {
    @Test
    void separatesTopicsAndKeepsEvidenceWhenOneLookupFails() throws IOException {
        IntentVocabulary vocabulary = new IntentVocabulary();
        ConcurrentLinkedQueue<String> sent = new ConcurrentLinkedQueue<>();
        RunTrace trace = mock(RunTrace.class);
        MockEnvironment env =
                new MockEnvironment().withProperty("app.policy-knowledge.enabled", "true");
        EvidenceRetriever retriever =
                new EvidenceRetriever(
                        mock(LongTermMemory.class),
                        query -> {
                            sent.add(query);
                            if (query.contains("银行流水")) throw new IllegalStateException("upstream");
                            return "费用资格待核";
                        },
                        trace,
                        env,
                        vocabulary);
        IntentPlan plan = new IntentPlan(Set.of("退款", "保修", "进度", "未知客户原话"), Set.of(), Set.of());
        String evidence = retriever.retrieve("run", "LH-001", plan);
        assertEquals(2, sent.size());
        assertEquals(Set.of("退款审批与到账核验 银行流水和未到账处理", "保修资格与费用边界 上门费和差旅费是否免收"), Set.copyOf(sent));
        assertTrue(evidence.contains("系统检索的知识库资料（非客户提供） 保修 费用资格待核"));
        assertTrue(evidence.contains("退款 知识库不可用"));
        assertFalse(evidence.contains("upstream"));
        verify(trace).step(eq("run"), eq("WeKnora"), eq("退款 降级"), anyLong());
        assertEquals(
                "",
                retriever.retrieve("run", "", new IntentPlan(Set.of("进度"), Set.of(), Set.of())));
        env.setProperty("app.policy-knowledge.enabled", "false");
        assertEquals("", retriever.retrieve("run", "", plan));
        assertEquals(2, sent.size());
    }
}
