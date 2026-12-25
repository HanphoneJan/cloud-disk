package com.clouddisk.storage.service.impl;

import com.clouddisk.common.constant.RedisKeyConstants;
import com.clouddisk.common.exception.BucketNotFoundException;
import com.clouddisk.common.exception.ObjectNotFoundException;
import com.clouddisk.common.storage.DeleteResult;
import com.clouddisk.common.storage.ObjectStat;
import com.clouddisk.common.storage.StorageBackend;
import com.clouddisk.common.util.HotKeyUtil;
import com.clouddisk.storage.backend.StorageBackendFactory;
import com.clouddisk.storage.dto.ObjectData;
import com.clouddisk.storage.dto.PresignedUrlResponse;
import com.clouddisk.storage.dto.UploadInitResponse;
import com.clouddisk.storage.producer.ObjectEventProducer;
import com.clouddisk.storage.service.ObjectService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class ObjectServiceImpl implements ObjectService {

    private final StorageBackendFactory storageBackendFactory;
    private final RedissonClient redissonClient;
    private final ObjectEventProducer objectEventProducer;
    private final com.clouddisk.storage.security.BucketOwnerResolver bucketOwnerResolver;

    @Override
    public UploadInitResponse putObject(String bucketName, String objectKey,
            String contentType, InputStream inputStream, long size,
            String md5Hash, Long userId) {

        // 秒传检查（使用热点 key 打散，随机读一个副本分散集群压力）
        // key 带 bucket，避免跨 Bucket 误命中或互相清理；且只有目标 key 与缓存 key 一致时才按秒传返回。
        if (md5Hash != null && !md5Hash.isBlank()) {
            String baseKey = RedisKeyConstants.KEY_UPLOAD_HASH + bucketName + ":" + md5Hash + ":" + size;
            String readKey = HotKeyUtil.hotKeyForRead(baseKey);
            RBucket<String> bucket = redissonClient.getBucket(readKey);
            String existingKey = bucket.get();
            StorageBackend backend = storageBackendFactory.getBackend(bucketName);
            if (existingKey != null && existingKey.equals(objectKey)) {
                try {
                    ObjectStat stat = backend.statObject(bucketName, existingKey);
                    String repairKey = RedisKeyConstants.KEY_UPLOAD_INDEX_REPAIR
                            + bucketName + ":" + md5Hash + ":" + size;
                    if (redissonClient.getBucket(repairKey)
                            .setIfAbsent("1", Duration.ofMinutes(5))) {
                        try {
                            // 幂等补发 Created 事件：修复缺失索引/状态，并把当前真实 etag 写回索引。
                            // 同一 Bucket+MD5+size 5 分钟内只发一次，避免热点秒传放大 outbox/MQ。
                            objectEventProducer.sendObjectCreatedEvent(
                                    bucketName, objectKey, stat.getEtag(), stat.getSize(),
                                    md5Hash,
                                    stat.getContentType() != null ? stat.getContentType() : contentType,
                                    userId);
                        } catch (Exception eventEx) {
                            log.warn("秒传命中但补发索引事件失败，等待 outbox 重试: bucket={}, objectKey={}",
                                    bucketName, existingKey, eventEx);
                        }
                    }
                    log.info("秒传命中: bucket={}, md5={}, objectKey={}", bucketName, md5Hash, existingKey);
                    return UploadInitResponse.instant(existingKey, stat.getEtag() != null ? stat.getEtag() : "");
                } catch (Exception e) {
                    for (String key : HotKeyUtil.hotKeysForWrite(baseKey)) {
                        redissonClient.getBucket(key).delete();
                    }
                    log.warn("秒传 Redis 命中但存储文件不存在，清除全部缓存副本: baseKey={}", baseKey);
                }
            }
        }

        // 正常上传
        try {
            ensureBucketExists(bucketName);
            StorageBackend backend = storageBackendFactory.getBackend(bucketName);
            backend.putObject(bucketName, objectKey, contentType, inputStream, size);

            // 获取 etag（重新 stat）
            String etag;
            try {
                etag = backend.statObject(bucketName, objectKey).getEtag();
            } catch (Exception e) {
                etag = "";
            }

            String baseKey = RedisKeyConstants.KEY_UPLOAD_HASH + bucketName + ":" + md5Hash + ":" + size;
            if (md5Hash != null && !md5Hash.isBlank()) {
                for (String key : HotKeyUtil.hotKeysForWrite(baseKey)) {
                    redissonClient.<String>getBucket(key)
                            .set(objectKey, RedisKeyConstants.UPLOAD_HASH_TTL_DAYS, TimeUnit.DAYS);
                }
            }

            log.info("上传成功: bucket={}, objectKey={}, size={}, etag={}", bucketName, objectKey, size, etag);

            // 发送对象创建事件（通过 outbox + RabbitMQ）—— 失败时补偿清理已上传对象和 outbox 记录
            try {
                objectEventProducer.sendObjectCreatedEvent(
                        bucketName, objectKey, etag, size, md5Hash, contentType, userId, true);
            } catch (Exception e) {
                try {
                    backend.removeObject(bucketName, objectKey);
                    log.warn("事件发送失败，已回滚对象: bucket={}, objectKey={}", bucketName, objectKey);
                } catch (Exception rollbackEx) {
                    log.error("事件发送失败且回滚对象也失败: bucket={}, objectKey={}", bucketName, objectKey, rollbackEx);
                }
                if (md5Hash != null && !md5Hash.isBlank()) {
                    for (String key : HotKeyUtil.hotKeysForWrite(baseKey)) {
                        redissonClient.getBucket(key).delete();
                    }
                }
                throw e;
            }

            return UploadInitResponse.uploaded(objectKey, etag);
        } catch (BucketNotFoundException e) {
            throw e;
        } catch (com.clouddisk.common.exception.BaseException e) {
            throw e;
        } catch (Exception e) {
            log.error("上传失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new com.clouddisk.common.exception.BaseException(
                    com.clouddisk.common.enums.S3ErrorCode.INTERNAL_ERROR, "Upload failed: " + e.getMessage());
        }
    }

    @Override
    public InputStream getObject(String bucketName, String objectKey) {
        try {
            StorageBackend backend = storageBackendFactory.getBackend(bucketName);
            return backend.getObject(bucketName, objectKey);
        } catch (BucketNotFoundException e) {
            throw e;
        } catch (Exception e) {
            log.error("获取对象失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new ObjectNotFoundException(objectKey);
        }
    }

    @Override
    public ObjectData getObjectWithMeta(String bucketName, String objectKey) {
        try {
            StorageBackend backend = storageBackendFactory.getBackend(bucketName);
            ObjectStat stat = backend.statObject(bucketName, objectKey);
            InputStream is = backend.getObject(bucketName, objectKey);
            return ObjectData.builder()
                    .inputStream(is)
                    .etag(stat.getEtag())
                    .size(stat.getSize())
                    .contentType(stat.getContentType())
                    .build();
        } catch (BucketNotFoundException e) {
            throw e;
        } catch (Exception e) {
            log.error("获取对象失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new ObjectNotFoundException(objectKey);
        }
    }

    @Override
    public Map<String, String> headObject(String bucketName, String objectKey) {
        try {
            StorageBackend backend = storageBackendFactory.getBackend(bucketName);
            ObjectStat stat = backend.statObject(bucketName, objectKey);
            Map<String, String> headers = new HashMap<>();
            headers.put("ETag", stat.getEtag());
            headers.put("Content-Length", String.valueOf(stat.getSize()));
            headers.put("Content-Type", stat.getContentType());
            ZonedDateTime lastModified = stat.getLastModified();
            headers.put("Last-Modified", lastModified != null ? lastModified.format(DateTimeFormatter.RFC_1123_DATE_TIME) : "");
            return headers;
        } catch (BucketNotFoundException e) {
            throw e;
        } catch (Exception e) {
            log.error("获取对象元数据失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new ObjectNotFoundException(objectKey);
        }
    }

    @Override
    public void deleteObject(String bucketName, String objectKey) {
        try {
            StorageBackend backend = storageBackendFactory.getBackend(bucketName);
            backend.removeObject(bucketName, objectKey);
        } catch (BucketNotFoundException e) {
            throw e;
        } catch (Exception e) {
            log.warn("删除对象时 MinIO 文件已不存在 (继续执行): bucket={}, objectKey={}, error={}",
                    bucketName, objectKey, e.getMessage());
        }
        objectEventProducer.sendObjectDeletedEvent(bucketName, objectKey);
    }

    @Override
    public DeleteResult deleteObjects(String bucketName, List<String> keys) {
        DeleteResult result;
        try {
            StorageBackend backend = storageBackendFactory.getBackend(bucketName);
            result = backend.removeObjects(bucketName, keys);
        } catch (BucketNotFoundException e) {
            throw e;
        } catch (Exception e) {
            log.error("批量删除对象失败: bucket={}, keys={}", bucketName, keys, e);
            throw new com.clouddisk.common.exception.BaseException(
                    com.clouddisk.common.enums.S3ErrorCode.INTERNAL_ERROR, "DeleteObjects failed: " + e.getMessage());
        }
        // 只对后端确认删除成功的 key 发事件；失败项保留给调用方重试
        for (String key : result.getDeleted()) {
            objectEventProducer.sendObjectDeletedEvent(bucketName, key);
        }
        return result;
    }

    @Override
    public Map<String, String> copyObject(String srcBucket, String srcKey, String destBucket, String destKey,
            Long userId) {
        Long srcOwner = bucketOwnerResolver.ownerOf(srcBucket);
        if (srcOwner == null) {
            throw new BucketNotFoundException(srcBucket);
        }
        if (userId == null || !srcOwner.equals(userId)) {
            throw new com.clouddisk.common.exception.BaseException(
                    com.clouddisk.common.enums.S3ErrorCode.ACCESS_DENIED, "Access Denied.");
        }
        try {
            StorageBackend backend = storageBackendFactory.getBackend(srcBucket);
            ObjectStat result = backend.copyObject(srcBucket, srcKey, destBucket, destKey);

            Map<String, String> map = new HashMap<>();
            map.put("ETag", result.getEtag());
            ZonedDateTime lastModified = result.getLastModified();
            map.put("LastModified", lastModified != null ? lastModified.format(DateTimeFormatter.RFC_1123_DATE_TIME) : "");
            log.info("对象已复制: {}/{} -> {}/{}", srcBucket, srcKey, destBucket, destKey);
            return map;
        } catch (BucketNotFoundException e) {
            throw e;
        } catch (Exception e) {
            log.error("对象复制失败: {}/{} -> {}/{}", srcBucket, srcKey, destBucket, destKey, e);
            throw new com.clouddisk.common.exception.BaseException(
                    com.clouddisk.common.enums.S3ErrorCode.INTERNAL_ERROR, "CopyObject failed: " + e.getMessage());
        }
    }

    private void ensureBucketExists(String bucketName) {
        try {
            StorageBackend backend = storageBackendFactory.getBackend(bucketName);
            if (!backend.bucketExists(bucketName)) {
                try {
                    backend.makeBucket(bucketName);
                    log.info("自动创建 Bucket: {}", bucketName);
                } catch (RuntimeException e) {
                    // 并发场景：其他线程可能已创建，重新检查
                    if (backend.bucketExists(bucketName)) {
                        log.debug("Bucket 已由并发请求创建: {}", bucketName);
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

    @Override
    public String getPresignedDownloadUrl(String bucketName, String objectKey, int expirySeconds) {
        String normalizedKey = objectKey.startsWith("/") ? objectKey.substring(1) : objectKey;
        try {
            StorageBackend backend = storageBackendFactory.getBackend(bucketName);
            return backend.presignGetObject(bucketName, normalizedKey, expirySeconds);
        } catch (BucketNotFoundException e) {
            throw e;
        } catch (UnsupportedOperationException e) {
            throw e;
        } catch (Exception e) {
            log.error("生成预签名下载 URL 失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new com.clouddisk.common.exception.BaseException(
                    com.clouddisk.common.enums.S3ErrorCode.INTERNAL_ERROR,
                    "Failed to generate pre-signed download URL: " + e.getMessage());
        }
    }

    @Override
    public PresignedUrlResponse generatePresignedUrl(String bucketName, String objectKey,
            String method, int expirySeconds) {
        // {*objectKey} 捕获前导 /，MinIO 中实际存储的 key 不含前导 /
        String normalizedKey = objectKey.startsWith("/") ? objectKey.substring(1) : objectKey;
        try {
            StorageBackend backend = storageBackendFactory.getBackend(bucketName);
            String url;
            if ("PUT".equalsIgnoreCase(method)) {
                url = backend.presignPutObject(bucketName, normalizedKey, expirySeconds);
            } else {
                url = backend.presignGetObject(bucketName, normalizedKey, expirySeconds);
            }
            log.info("预签名 URL 已生成: bucket={}, objectKey={}, method={}, expiry={}s",
                    bucketName, normalizedKey, method.toUpperCase(), expirySeconds);
            return PresignedUrlResponse.builder()
                    .url(url)
                    .expiresIn(expirySeconds)
                    .method(method.toUpperCase())
                    .bucket(bucketName)
                    .objectKey(normalizedKey)
                    .build();
        } catch (UnsupportedOperationException e) {
            throw e;
        } catch (BucketNotFoundException e) {
            throw e;
        } catch (Exception e) {
            log.error("生成预签名 URL 失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new com.clouddisk.common.exception.BaseException(
                    com.clouddisk.common.enums.S3ErrorCode.INTERNAL_ERROR,
                    "Failed to generate pre-signed URL: " + e.getMessage());
        }
    }
}
