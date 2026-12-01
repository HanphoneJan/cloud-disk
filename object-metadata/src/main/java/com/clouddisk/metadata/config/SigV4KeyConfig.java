package com.clouddisk.metadata.config;

import com.clouddisk.common.sigv4.SecretCipher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * SK 的加解密器。主密钥必须由环境注入，缺了就不启动 —— 用一个默认值
 * 等于把「库拖走也解不出 SK」这层保护悄悄关掉。
 */
@Configuration
public class SigV4KeyConfig {

    @Bean
    public SecretCipher secretCipher(@Value("${S3_KEY_ENCRYPTION_SECRET:}") String masterSecret) {
        return new SecretCipher(masterSecret);
    }
}
