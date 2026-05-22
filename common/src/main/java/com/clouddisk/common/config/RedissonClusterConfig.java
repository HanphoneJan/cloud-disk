package com.clouddisk.common.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.api.RedissonReactiveClient;
import org.redisson.config.Config;
import org.redisson.spring.starter.RedissonAutoConfigurationV2;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Redis Cluster 模式下的 Redisson 客户端配置。
 * 取代默认的 standalone 模式自动配置。
 */
@AutoConfiguration
@AutoConfigureBefore(RedissonAutoConfigurationV2.class)
@ConditionalOnClass(Redisson.class)
public class RedissonClusterConfig {

    private static final Logger log = LoggerFactory.getLogger(RedissonClusterConfig.class);

    @Value("${clouddisk.redis.cluster-nodes}")
    private String clusterNodes;

    @Primary
    @Bean(name = "redisson", destroyMethod = "shutdown")
    public RedissonClient redissonClient() {
        String[] nodes = clusterNodes.split(",");
        Config config = new Config();
        config.useClusterServers()
                .addNodeAddress(prefixRedis(nodes))
                .setConnectTimeout(5000)
                .setTimeout(3000)
                .setRetryAttempts(3)
                .setRetryInterval(1500)
                .setCheckSlotsCoverage(false);
        log.info("RedissonClient configured for Redis Cluster with {} nodes", nodes.length);
        return Redisson.create(config);
    }

    @Bean
    public RedissonReactiveClient redissonReactiveClient(RedissonClient redissonClient) {
        log.info("RedissonReactiveClient created from RedissonClient");
        return redissonClient.reactive();
    }

    private String[] prefixRedis(String[] hosts) {
        String[] result = new String[hosts.length];
        for (int i = 0; i < hosts.length; i++) {
            result[i] = "redis://" + hosts[i].trim();
        }
        return result;
    }
}
