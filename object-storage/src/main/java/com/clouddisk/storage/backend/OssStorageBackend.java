package com.clouddisk.storage.backend;

import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.model.*;
import com.clouddisk.common.storage.DeleteResult;
import com.clouddisk.common.storage.ObjectStat;
import com.clouddisk.common.storage.PartInfo;
import com.clouddisk.common.storage.StorageBackend;
import com.clouddisk.common.storage.StorageType;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
public class OssStorageBackend implements StorageBackend {

    @Value("${storage.oss.endpoint:oss-cn-hangzhou.aliyuncs.com}")
    private String endpoint;

    @Value("${storage.oss.access-key-id:}")
    private String accessKeyId;

    @Value("${storage.oss.access-key-secret:}")
    private String accessKeySecret;

    private OSS ossClient;

    @PostConstruct
    public void init() {
        if (accessKeyId != null && !accessKeyId.isBlank()
                && accessKeySecret != null && !accessKeySecret.isBlank()) {
            ossClient = new OSSClientBuilder().build(endpoint, accessKeyId, accessKeySecret);
            log.info("OSS 客户端已初始化: endpoint={}", endpoint);
        } else {
            log.warn("OSS 未配置 accessKeyId/accessKeySecret，OssStorageBackend 不可用");
        }
    }

    @PreDestroy
    public void destroy() {
        if (ossClient != null) {
            ossClient.shutdown();
        }
    }

    private void ensureClient() {
        if (ossClient == null) {
            throw new IllegalStateException("OSS client 未初始化，请配置 storage.oss.access-key-id 和 storage.oss.access-key-secret");
        }
    }

    @Override
    public StorageType getType() {
        return StorageType.OSS;
    }

    // ===== Bucket =====

    @Override
    public boolean bucketExists(String bucketName) {
        ensureClient();
        return ossClient.doesBucketExist(bucketName);
    }

    @Override
    public void makeBucket(String bucketName) {
        ensureClient();
        ossClient.createBucket(bucketName);
        log.info("OSS Bucket 已创建: {}", bucketName);
    }

    // ===== CRUD =====

    @Override
    public void putObject(String bucketName, String objectKey, String contentType, InputStream data, long size) {
        ensureClient();
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentType(contentType);
        metadata.setContentLength(size);
        ossClient.putObject(bucketName, objectKey, data, metadata);
        log.debug("OSS putObject: bucket={}, key={}", bucketName, objectKey);
    }

    @Override
    public InputStream getObject(String bucketName, String objectKey) {
        ensureClient();
        OSSObject ossObject = ossClient.getObject(bucketName, objectKey);
        return ossObject.getObjectContent();
    }

    @Override
    public ObjectStat statObject(String bucketName, String objectKey) {
        ensureClient();
        ObjectMetadata metadata = ossClient.getObjectMetadata(bucketName, objectKey);
        return ObjectStat.builder()
                .etag(metadata.getETag())
                .size(metadata.getContentLength())
                .contentType(metadata.getContentType())
                .lastModified(metadata.getLastModified() != null
                        ? ZonedDateTime.ofInstant(metadata.getLastModified().toInstant(), ZoneId.systemDefault())
                        : null)
                .build();
    }

    @Override
    public void removeObject(String bucketName, String objectKey) {
        ensureClient();
        ossClient.deleteObject(bucketName, objectKey);
    }

    @Override
    public DeleteResult removeObjects(String bucketName, List<String> keys) {
        ensureClient();
        List<String> keyList = new ArrayList<>(keys);
        DeleteObjectsResult result = ossClient.deleteObjects(
                new DeleteObjectsRequest(bucketName).withKeys(keyList));
        for (String deleted : result.getDeletedObjects()) {
            log.debug("OSS 批量删除: {}", deleted);
        }
        // OSS 的 deleteObjects 要么整批成功要么抛 OSSException，失败由调用方按整批失败处理
        return DeleteResult.success(keys);
    }

    @Override
    public ObjectStat copyObject(String srcBucket, String srcKey, String destBucket, String destKey) {
        ensureClient();
        ossClient.copyObject(srcBucket, srcKey, destBucket, destKey);
        return statObject(destBucket, destKey);
    }

    // ===== Multipart (使用 OSS 原生 API) =====

    private String mpUploadId(String bucketName, String objectKey) {
        return bucketName + "/" + objectKey;
    }

    @Override
    public String initiateMultipartUpload(String bucketName, String objectKey) {
        ensureClient();
        InitiateMultipartUploadRequest request = new InitiateMultipartUploadRequest(bucketName, objectKey);
        InitiateMultipartUploadResult result = ossClient.initiateMultipartUpload(request);
        log.debug("OSS initiateMultipartUpload: bucket={}, key={}, uploadId={}", bucketName, objectKey, result.getUploadId());
        return result.getUploadId();
    }

    @Override
    public String uploadPart(String bucketName, String objectKey, String uploadId,
                             int partNumber, byte[] data, int length) {
        ensureClient();
        UploadPartRequest request = new UploadPartRequest();
        request.setBucketName(bucketName);
        request.setKey(objectKey);
        request.setUploadId(uploadId);
        request.setPartNumber(partNumber);
        request.setPartSize(length);
        request.setInputStream(new ByteArrayInputStream(data, 0, length));

        UploadPartResult result = ossClient.uploadPart(request);
        return result.getETag();
    }

    @Override
    public String completeMultipartUpload(String bucketName, String objectKey, String uploadId,
                                          List<PartInfo> parts) {
        ensureClient();
        List<PartETag> partETags = parts.stream()
                .map(p -> new PartETag(p.getPartNumber(), p.getEtag()))
                .toList();

        CompleteMultipartUploadRequest request = new CompleteMultipartUploadRequest(
                bucketName, objectKey, uploadId, partETags);
        CompleteMultipartUploadResult result = ossClient.completeMultipartUpload(request);
        log.info("OSS completeMultipartUpload: bucket={}, key={}, etag={}", bucketName, objectKey, result.getETag());
        return result.getETag();
    }

    @Override
    public void abortMultipartUpload(String bucketName, String objectKey, String uploadId,
                                     List<Integer> partNumbers) {
        ensureClient();
        AbortMultipartUploadRequest request = new AbortMultipartUploadRequest(bucketName, objectKey, uploadId);
        ossClient.abortMultipartUpload(request);
        log.info("OSS abortMultipartUpload: bucket={}, key={}", bucketName, objectKey);
    }

    // ===== Pre-signed URL =====

    @Override
    public String presignGetObject(String bucketName, String objectKey, int expirySeconds) {
        throw new UnsupportedOperationException("Pre-signed URLs are not yet supported for OSS storage");
    }

    @Override
    public String presignPutObject(String bucketName, String objectKey, int expirySeconds) {
        throw new UnsupportedOperationException("Pre-signed URLs are not yet supported for OSS storage");
    }
}
