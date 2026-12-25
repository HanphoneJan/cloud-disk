package com.clouddisk.metadata.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

@Configuration
public class RestTemplateConfig {

    /**
     * 服务间调用的 RestTemplate。
     *
     * <p>默认的 {@code new RestTemplate()} 没有连接/读取超时：object-storage 或存储后端
     * 卡住时，调用线程（Tomcat 请求线程或 XXL-Job 线程）会一直被占住。这里显式配置超时，
     * 超时后异常沿调用方既有失败路径处理（保留索引行，下一轮重试）。
     */
    @Bean
    @LoadBalanced
    public RestTemplate restTemplate(
            @Value("${clouddisk.internal-token:}") String internalToken,
            @Value("${clouddisk.internal-http.connect-timeout-ms:1000}") int connectTimeoutMs,
            @Value("${clouddisk.internal-http.read-timeout-ms:10000}") int readTimeoutMs) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeoutMs);
        requestFactory.setReadTimeout(readTimeoutMs);

        RestTemplate restTemplate = new RestTemplate(requestFactory);
        if (internalToken != null && !internalToken.isBlank()) {
            restTemplate.getInterceptors().add((request, body, execution) -> {
                request.getHeaders().set("X-Internal-Token", internalToken);
                return execution.execute(request, body);
            });
        }
        return restTemplate;
    }
}
