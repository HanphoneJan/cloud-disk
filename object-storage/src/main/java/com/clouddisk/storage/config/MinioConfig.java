package com.clouddisk.storage.config;

import io.minio.MinioClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * MinIO 客户端配置。
 * <p>
 * 创建两个 MinioClient：
 * <ul>
 *   <li>{@code minioClient} — 日常 CRUD 操作（内部端点，如 {@code minio:9000}）</li>
 *   <li>{@code presignMinioClient} — 预签名 URL 生成（公开端点，如 {@code host.docker.internal:39000}），
 *       确保签名中的 Host 与客户端访问的 Host 一致</li>
 * </ul>
 */
@Configuration
public class MinioConfig {

    @Value("${minio.endpoint:http://localhost:39000}")
    private String endpoint;

    @Value("${minio.public-endpoint:http://localhost:39000}")
    private String publicEndpoint;

    @Value("${minio.access-key:minioadmin}")
    private String accessKey;

    @Value("${minio.secret-key:minioadmin}")
    private String secretKey;

    @Bean
    @Primary
    public MinioClient minioClient() {
        return buildClient(endpoint);
    }

    @Bean
    @Qualifier("presignMinioClient")
    public MinioClient presignMinioClient() {
        return buildClient(publicEndpoint);
    }

    private MinioClient buildClient(String url) {
        String trimmed = url.trim();
        boolean secure = trimmed.startsWith("https://");
        String host = trimmed.replaceFirst("^https?://", "");
        int port = secure ? 443 : 9000;
        int colonIdx = host.lastIndexOf(':');
        if (colonIdx > 0) {
            port = Integer.parseInt(host.substring(colonIdx + 1));
            host = host.substring(0, colonIdx);
        }
        return MinioClient.builder()
                .endpoint(host, port, secure)
                .credentials(accessKey, secretKey)
                .build();
    }
}
