package com.clouddisk.storage.backend;

import com.clouddisk.common.constant.RedisKeyConstants;
import com.clouddisk.common.exception.BucketNotFoundException;
import com.clouddisk.common.storage.StorageBackend;
import com.clouddisk.common.storage.StorageType;
import com.clouddisk.common.util.HotKeyUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class StorageBackendFactory {

    private final MinioStorageBackend minioBackend;
    private final LocalStorageBackend localBackend;
    private final OssStorageBackend ossBackend;
    private final JdbcTemplate jdbcTemplate;
    private final RedissonClient redissonClient;

    private Map<StorageType, StorageBackend> backends;

    @jakarta.annotation.PostConstruct
    public void init() {
        backends = Map.of(
                StorageType.MINIO, minioBackend,
                StorageType.LOCAL, localBackend,
                StorageType.OSS, ossBackend
        );
        log.info("StorageBackendFactory 已初始化: backends={}", backends.keySet());
    }

    /**
     * 根据 Bucket 名获取对应的存储后端
     */
    public StorageBackend getBackend(String bucketName) {
        StorageType type = getStorageType(bucketName);
        StorageBackend backend = backends.get(type);
        if (backend == null) {
            throw new IllegalStateException("No StorageBackend for type: " + type);
        }
        return backend;
    }

    /**
     * 确保后端里真的存在这个 Bucket。
     *
     * <p>上传（单段与分片）都可能是一个新 Bucket 的第一次写入：客户端通过
     * CreateBucket 建的桶只写了 MySQL，没写 MinIO，所以写入前要补一次。
     */
    public void ensureBucketExists(String bucketName) {
        try {
            StorageBackend backend = getBackend(bucketName);
            if (!backend.bucketExists(bucketName)) {
                try {
                    backend.makeBucket(bucketName);
                    log.info("自动创建 Bucket: {}", bucketName);
                } catch (RuntimeException e) {
                    if (backend.bucketExists(bucketName)) {
                        return;
                    }
                    throw e;
                }
            }
        } catch (BucketNotFoundException e) {
            throw e;
        } catch (Exception e) {
            throw new BucketNotFoundException(bucketName);
        }
    }

    private StorageType getStorageType(String bucketName) {
        // 1. Redis 缓存（使用热点 key 打散，随机读一个副本分散集群压力）
        String baseKey = RedisKeyConstants.KEY_BUCKET_STORAGE + bucketName;
        String readKey = HotKeyUtil.hotKeyForRead(baseKey);
        RBucket<String> cache = redissonClient.getBucket(readKey);
        String cached = cache.get();
        if (cached != null) {
            return StorageType.valueOf(cached);
        }

        // 2. 查 MySQL
        String sql = "SELECT storage_type FROM bucket_info WHERE bucket_name = ? AND status = 'ACTIVE'";
        String typeStr;
        try {
            typeStr = jdbcTemplate.queryForObject(sql, String.class, bucketName);
        } catch (Exception e) {
            log.error("查询 Bucket 存储类型失败: bucket={}", bucketName, e);
            throw new BucketNotFoundException(bucketName);
        }

        if (typeStr == null) {
            throw new BucketNotFoundException(bucketName);
        }

        StorageType type = StorageType.valueOf(typeStr);

        // 3. 写入 Redis 缓存（写所有副本保证一致性）
        for (String key : HotKeyUtil.hotKeysForWrite(baseKey)) {
            redissonClient.getBucket(key).set(type.name(),
                    RedisKeyConstants.BUCKET_STORAGE_TTL_HOURS, TimeUnit.HOURS);
        }

        return type;
    }
}
