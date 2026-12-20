package com.aftersales.care.agent.harness;

import io.agentscope.core.state.InMemoryAgentStateStore;
import io.agentscope.harness.agent.DistributedStore;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.filesystem.spec.RemoteFilesystemSpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** 按环境装配助手的运行存储，业务会话和审计仍由应用保管。 */
@FunctionalInterface
public interface HarnessStorage {
    /** 为本轮助手选择已配置的状态存储，不从容器动态查找依赖。 */
    void configure(HarnessAgent.Builder builder);

    /** 启动时只注册当前环境需要的存储策略。 */
    @Configuration(proxyBeanMethods = false)
    class StorageConfiguration {
        /** 本地每次问答独占一份内存状态，避免 SDK 把提问和工具结果写进用户目录。 */
        @Bean
        @Profile("!remote")
        HarnessStorage localHarnessStorage() {
            return builder -> builder.stateStore(new InMemoryAgentStateStore());
        }

        /** 远程运行必须配置分布式存储。缺少依赖时启动失败，避免静默退回本地磁盘。 */
        @Bean
        @Profile("remote")
        HarnessStorage remoteHarnessStorage(DistributedStore store) {
            return builder ->
                    builder.distributedStore(store).filesystem(new RemoteFilesystemSpec());
        }
    }
}
