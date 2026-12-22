package com.clouddisk.metadata.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

@Configuration
public class RestTemplateConfig {

    @Bean
    @LoadBalanced
    public RestTemplate restTemplate(@Value("${clouddisk.internal-token:}") String internalToken) {
        RestTemplate restTemplate = new RestTemplate();
        if (internalToken != null && !internalToken.isBlank()) {
            restTemplate.getInterceptors().add((request, body, execution) -> {
                request.getHeaders().set("X-Internal-Token", internalToken);
                return execution.execute(request, body);
            });
        }
        return restTemplate;
    }
}
