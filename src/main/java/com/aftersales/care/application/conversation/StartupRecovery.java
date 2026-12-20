package com.aftersales.care.application.conversation;

import com.aftersales.care.memory.conversation.ConversationStore;
import com.aftersales.care.observability.metrics.UsageLedger;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 服务重启后不自动重发上次未完成的模型请求，因为供应商可能已经收费。 */
@Component
@RequiredArgsConstructor
public class StartupRecovery implements ApplicationRunner {
    private final ConversationStore turns;
    private final UsageLedger ledger;

    /** 单实例启动时，把上次未完成的对话标为中断，把未结束的计费记录标为用量未知。 */
    @Transactional
    public void run(ApplicationArguments args) {
        turns.recover();
        ledger.recover();
    }
}
