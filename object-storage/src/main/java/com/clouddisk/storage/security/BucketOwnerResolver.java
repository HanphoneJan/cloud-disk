package com.clouddisk.storage.security;

import com.clouddisk.common.exception.BucketNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 查 Bucket 归属人。
 *
 * <p>object-storage 本来就直连 MySQL 读过 {@code bucket_info.storage_type}
 * （见 {@code StorageBackendFactory}），这里复用同一条连接读 owner_user_id，
 * 不额外走服务调用。
 *
 * <p>缓存 TTL 取 5 分钟，比 storage_type 的 1 小时短：Bucket 转移后要尽快生效。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BucketOwnerResolver {

    private static final String KEY_PREFIX = "bucket:owner:";
    private static final int TTL_MINUTES = 5;

    private final JdbcTemplate jdbcTemplate;
    private final RedissonClient redissonClient;

    /**
     * @return Bucket 的 owner_user_id；Bucket 不存在（或已删除）返回 null
     */
    public Long ownerOf(String bucketName) {
        String key = KEY_PREFIX + bucketName;
        RBucket<String> cache = redissonClient.getBucket(key);
        String cached = cache.get();
        if (cached != null) {
            return Long.valueOf(cached);
        }

        List<Long> owners;
        try {
            owners = jdbcTemplate.queryForList(
                    "SELECT owner_user_id FROM bucket_info "
                            + "WHERE bucket_name = ? AND status = 'ACTIVE'",
                    Long.class, bucketName);
        } catch (Exception e) {
            log.error("查询 Bucket 归属失败: bucket={}", bucketName, e);
            throw new BucketNotFoundException(bucketName);
        }

        if (owners.isEmpty() || owners.get(0) == null) {
            return null;
        }

        Long owner = owners.get(0);
        cache.set(String.valueOf(owner), TTL_MINUTES, TimeUnit.MINUTES);
        return owner;
    }
}
