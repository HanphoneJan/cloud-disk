package com.clouddisk.storage.config;

import com.clouddisk.common.sigv4.SecretCipher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * SK 的加解密器，主密钥由环境注入（与 object-metadata 用同一个值）。
 */
@Configuration
public class SigV4KeyConfig {

    @Bean
    public SecretCipher secretCipher(@Value("${S3_KEY_ENCRYPTION_SECRET:}") String masterSecret) {
        return new SecretCipher(masterSecret);
    }
}
