package com.aftersales.care.infrastructure.redis;

import io.agentscope.extensions.redis.RedisDistributedStore;
import io.agentscope.harness.agent.DistributedStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.RedisClient;

/** 为远程环境配置 Redis，给售后助手单独划分存储位置。 */
@Configuration
@Profile("remote")
public class RemoteStore {
    /** 按配置连接指定的 Redis 数据库，设置登录信息和读写超时。应用关闭时由 Spring 关闭连接。 */
    @Bean(destroyMethod = "close")
    RedisClient careRedis(RedisProperties props) {
        return RedisClient.builder()
                .hostAndPort(props.getHost(), props.getPort())
                .clientConfig(
                        DefaultJedisClientConfig.builder()
                                .user(props.getUsername())
                                .password(props.getPassword())
                                .database(props.getDatabase())
                                .socketTimeoutMillis(Math.toIntExact(props.getTimeout().toMillis()))
                                .connectionTimeoutMillis(
                                        Math.toIntExact(props.getConnectTimeout().toMillis()))
                                .build())
                .build();
    }

    /** 给售后工作区的 Redis 键加上独立前缀，避免和其他应用使用同一个键。 */
    @Bean
    DistributedStore store(
            RedisClient redis, @Value("${app.memory.key-prefix:care:}") String prefix) {
        return RedisDistributedStore.fromJedis(redis, prefix + "care:workspace:v1:");
    }
}
