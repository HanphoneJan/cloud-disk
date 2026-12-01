package com.clouddisk.storage.service.impl;

import com.clouddisk.common.constant.RedisKeyConstants;
import com.clouddisk.common.exception.InvalidPartException;
import com.clouddisk.common.exception.InvalidPartOrderException;
import com.clouddisk.common.storage.PartInfo;
import com.clouddisk.common.storage.StorageBackend;
import com.clouddisk.storage.backend.StorageBackendFactory;
import com.clouddisk.storage.dto.CompleteMultipartUploadRequest;
import com.clouddisk.storage.dto.UploadInitResponse;
import com.clouddisk.storage.producer.ObjectEventProducer;
import com.clouddisk.storage.service.MultipartUploadService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RMap;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Multipart Upload 服务实现
 * Redis 维护上传状态：parts:{uploadId} → Map<partNumber, etag|size>
 * 存储操作委托给 StorageBackend
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MultipartUploadServiceImpl implements MultipartUploadService {

    private final StorageBackendFactory storageBackendFactory;
    private final RedissonClient redissonClient;
    private final ObjectEventProducer objectEventProducer;

    @Override
    public String createMultipartUpload(String bucketName, String objectKey, Long userId) {
        // CreateBucket 只写 MySQL，MinIO 里的桶要等第一次写入才建；
        // 分片可能是新桶的第一次写入，先补上，否则 Initiate 之后的 UploadPart 会 500
        storageBackendFactory.ensureBucketExists(bucketName);
        StorageBackend backend = storageBackendFactory.getBackend(bucketName);

        // 由后端决定 uploadId：MINIO/本地自行生成，OSS 由 API 返回
        String backendUploadId = backend.initiateMultipartUpload(bucketName, objectKey);
        String uploadId = (backendUploadId != null) ? backendUploadId : generateUuidV7();

        // Redis 初始化上传状态
        RMap<Integer, String> partsMap = redissonClient.getMap(RedisKeyConstants.KEY_PARTS + uploadId);
        partsMap.put(-1, "init");
        partsMap.expire(RedisKeyConstants.UPLOAD_EXPIRE_HOURS, TimeUnit.HOURS);

        log.info("分片上传初始化: bucket={}, objectKey={}, uploadId={}, backend={}",
                bucketName, objectKey, uploadId, backend.getType());
        return uploadId;
    }

    @Override
    public String uploadPart(String bucketName, String objectKey, String uploadId,
            int partNumber, byte[] data, int length) throws Exception {

        // 校验 uploadId 存在
        RMap<Integer, String> partsMap = redissonClient.getMap(RedisKeyConstants.KEY_PARTS + uploadId);
        if (!partsMap.isExists()) {
            throw new InvalidPartException("NoSuchUpload: " + uploadId);
        }

        // 委托给后端
        StorageBackend backend = storageBackendFactory.getBackend(bucketName);
        String etag = backend.uploadPart(bucketName, objectKey, uploadId, partNumber, data, length);

        // Redis 记录分片状态: etag|size
        partsMap.put(partNumber, etag + "|" + length);

        log.debug("分片已上传: uploadId={}, partNumber={}, etag={}, size={}", uploadId, partNumber, etag, length);
        return etag;
    }

    @Override
    public UploadInitResponse completeMultipartUpload(String bucketName, String objectKey,
            String uploadId, CompleteMultipartUploadRequest request) throws Exception {

        RMap<Integer, String> partsMap = redissonClient.getMap(RedisKeyConstants.KEY_PARTS + uploadId);
        if (!partsMap.isExists()) {
            throw new InvalidPartException("NoSuchUpload: " + uploadId);
        }

        // 校验 parts 完整性和顺序
        List<CompleteMultipartUploadRequest.PartInfo> requestParts = request.getParts();
        if (requestParts == null || requestParts.isEmpty()) {
            throw new InvalidPartException("No parts specified for upload " + uploadId);
        }

        // 校验升序排列
        for (int i = 1; i < requestParts.size(); i++) {
            if (requestParts.get(i).getPartNumber() <= requestParts.get(i - 1).getPartNumber()) {
                throw new InvalidPartOrderException();
            }
        }

        // 计算总大小 & 构建 PartInfo 列表
        long totalSize = 0;
        List<PartInfo> partInfos = new ArrayList<>();
        for (CompleteMultipartUploadRequest.PartInfo part : requestParts) {
            String storedValue = partsMap.get(part.getPartNumber());
            if (storedValue == null) {
                throw new InvalidPartException(
                        "Part " + part.getPartNumber() + " not found in upload " + uploadId);
            }
            String[] parts = storedValue.split("\\|");
            String expectedEtag = parts[0];
            long partSize = parts.length > 1 ? Long.parseLong(parts[1]) : 0;

            // ETag 兼容处理
            if (!expectedEtag.equals(part.getEtag()) && !expectedEtag.equals(unquote(part.getEtag()))) {
                throw new InvalidPartException(
                        "ETag mismatch for part " + part.getPartNumber() +
                        " in upload " + uploadId);
            }

            totalSize += partSize;
            partInfos.add(PartInfo.builder()
                    .partNumber(part.getPartNumber())
                    .etag(expectedEtag)
                    .size(partSize)
                    .build());
        }

        // 委托后端合并分片
        StorageBackend backend = storageBackendFactory.getBackend(bucketName);
        String etag = backend.completeMultipartUpload(bucketName, objectKey, uploadId, partInfos);

        // 清理 Redis 状态
        partsMap.delete();

        log.info("分片合并完成: bucket={}, objectKey={}, uploadId={}, etag={}",
                bucketName, objectKey, uploadId, etag);

        // 发送 ObjectCreated 事件（对象索引写入）
        objectEventProducer.sendObjectCreatedEvent(
                bucketName, objectKey, etag, totalSize, null, "application/octet-stream", null);

        return UploadInitResponse.uploaded(objectKey, etag);
    }

    @Override
    public void abortMultipartUpload(String bucketName, String objectKey, String uploadId) {
        RMap<Integer, String> partsMap = redissonClient.getMap(RedisKeyConstants.KEY_PARTS + uploadId);
        if (partsMap.isExists()) {
            List<Integer> partNumbers = partsMap.keySet().stream()
                    .filter(k -> k != -1)
                    .collect(Collectors.toList());

            StorageBackend backend = storageBackendFactory.getBackend(bucketName);
            backend.abortMultipartUpload(bucketName, objectKey, uploadId, partNumbers);

            partsMap.delete();
        }
        log.info("分片上传已取消: uploadId={}", uploadId);
    }

    @Override
    public List<Map<String, Object>> listParts(String bucketName, String objectKey, String uploadId) {
        RMap<Integer, String> partsMap = redissonClient.getMap(RedisKeyConstants.KEY_PARTS + uploadId);
        if (!partsMap.isExists()) {
            throw new InvalidPartException("NoSuchUpload: " + uploadId);
        }

        return partsMap.entrySet().stream()
                .filter(entry -> entry.getKey() != -1)
                .map(entry -> {
                    Map<String, Object> part = new HashMap<>();
                    String[] parts = entry.getValue().split("\\|");
                    part.put("PartNumber", entry.getKey());
                    part.put("ETag", parts[0]);
                    part.put("Size", parts.length > 1 ? Long.parseLong(parts[1]) : 0L);
                    part.put("LastModified", new Date());
                    return part;
                })
                .collect(Collectors.toList());
    }

    /** 生成 UUID v7 (基于时间戳) */
    private String generateUuidV7() {
        long timestamp = Instant.now().toEpochMilli();
        long random = new SecureRandom().nextLong();
        return String.format("%08x-%s-%04x-%04x-%012x",
                (int)(timestamp >> 16),
                String.format("%04x", (int)(timestamp & 0xFFFF)),
                (int)((random >> 48) & 0xFFFF),
                (int)((random >> 32) & 0xFFFF),
                random & 0xFFFFFFFFFFFFL);
    }

    /** 去除 ETag 引号 */
    private String unquote(String etag) {
        if (etag == null) return null;
        return etag.replaceAll("^\"|\"$", "");
    }
}
