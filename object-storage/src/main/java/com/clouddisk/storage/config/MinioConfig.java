package com.clouddisk.storage.config;

import io.minio.MinioClient;
import okhttp3.ConnectionPool;
import okhttp3.OkHttpClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.concurrent.TimeUnit;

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
        OkHttpClient httpClient = new OkHttpClient.Builder()
                .connectionPool(new ConnectionPool(5, 5, TimeUnit.MINUTES))
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .build();
        return MinioClient.builder()
                .endpoint(host, port, secure)
                .credentials(accessKey, secretKey)
                .httpClient(httpClient)
                .build();
    }
}
