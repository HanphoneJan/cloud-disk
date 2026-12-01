package com.clouddisk.metadata.config;

import com.clouddisk.common.sigv4.SigV4CredentialProvider;
import com.clouddisk.metadata.service.AccessKeyService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SigV4CredentialConfig {

    @Bean
    public SigV4CredentialProvider sigV4CredentialProvider(AccessKeyService accessKeyService) {
        return accessKeyService::resolve;
    }
}
