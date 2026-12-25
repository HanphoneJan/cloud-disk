package com.clouddisk.storage.backend;

import com.clouddisk.common.storage.DeleteResult;
import com.clouddisk.common.storage.ObjectStat;
import com.clouddisk.common.storage.PartInfo;
import com.clouddisk.common.storage.StorageBackend;
import com.clouddisk.common.storage.StorageType;
import io.minio.*;
import io.minio.http.Method;
import io.minio.messages.DeleteError;
import io.minio.messages.DeleteObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
public class MinioStorageBackend implements StorageBackend {

    private final MinioClient minioClient;
    private final MinioClient presignMinioClient;

    public MinioStorageBackend(MinioClient minioClient,
                               @Qualifier("presignMinioClient") MinioClient presignMinioClient) {
        this.minioClient = minioClient;
        this.presignMinioClient = presignMinioClient;
    }

    @Override
    public StorageType getType() {
        return StorageType.MINIO;
    }

    // ===== Bucket =====

    @Override
    public boolean bucketExists(String bucketName) {
        try {
            return minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucketName).build());
        } catch (io.minio.errors.ErrorResponseException e) {
            if ("NoSuchBucket".equals(e.errorResponse().code())) {
                return false;
            }
            log.error("MinIO bucketExists 失败 (API错误): bucket={}, code={}", bucketName, e.errorResponse().code(), e);
            throw new RuntimeException("MinIO bucketExists API error: " + e.getMessage(), e);
        } catch (io.minio.errors.InsufficientDataException e) {
            log.error("MinIO bucketExists 失败 (网络不足): bucket={}", bucketName, e);
            throw new RuntimeException("MinIO connection failed: " + e.getMessage(), e);
        } catch (io.minio.errors.InternalException e) {
            log.error("MinIO bucketExists 失败 (内部错误): bucket={}", bucketName, e);
            throw new RuntimeException("MinIO internal error: " + e.getMessage(), e);
        } catch (Exception e) {
            log.error("MinIO bucketExists 失败 (未知异常): bucket={}", bucketName, e);
            throw new RuntimeException("MinIO bucketExists failed: " + e.getMessage(), e);
        }
    }

    @Override
    public void makeBucket(String bucketName) {
        try {
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
            log.info("MinIO Bucket 已创建: {}", bucketName);
        } catch (Exception e) {
            log.error("MinIO makeBucket 失败: bucket={}", bucketName, e);
            throw new RuntimeException("MinIO makeBucket failed: " + e.getMessage(), e);
        }
    }

    // ===== CRUD =====

    @Override
    public void putObject(String bucketName, String objectKey, String contentType, InputStream data, long size) {
        try {
            minioClient.putObject(
                    PutObjectArgs.builder()
                            .bucket(bucketName)
                            .object(objectKey)
                            .contentType(contentType)
                            .stream(data, size, -1)
                            .build());
        } catch (Exception e) {
            log.error("MinIO putObject 失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new RuntimeException("MinIO putObject failed: " + e.getMessage(), e);
        }
    }

    @Override
    public InputStream getObject(String bucketName, String objectKey) {
        try {
            return minioClient.getObject(GetObjectArgs.builder()
                    .bucket(bucketName).object(objectKey).build());
        } catch (Exception e) {
            log.error("MinIO getObject 失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new RuntimeException("MinIO getObject failed: " + e.getMessage(), e);
        }
    }

    @Override
    public ObjectStat statObject(String bucketName, String objectKey) {
        try {
            StatObjectResponse stat = minioClient.statObject(
                    StatObjectArgs.builder().bucket(bucketName).object(objectKey).build());
            return ObjectStat.builder()
                    .etag(stat.etag())
                    .size(stat.size())
                    .contentType(stat.contentType())
                    .lastModified(stat.lastModified())
                    .build();
        } catch (Exception e) {
            log.error("MinIO statObject 失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new RuntimeException("MinIO statObject failed: " + e.getMessage(), e);
        }
    }

    @Override
    public void removeObject(String bucketName, String objectKey) {
        try {
            minioClient.removeObject(RemoveObjectArgs.builder()
                    .bucket(bucketName).object(objectKey).build());
        } catch (Exception e) {
            log.error("MinIO removeObject 失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new RuntimeException("MinIO removeObject failed: " + e.getMessage(), e);
        }
    }

    @Override
    public DeleteResult removeObjects(String bucketName, List<String> keys) {
        List<DeleteObject> objects = keys.stream()
                .map(DeleteObject::new)
                .toList();
        DeleteResult result = new DeleteResult();
        java.util.Set<String> failed = new java.util.HashSet<>();
        try {
            Iterable<io.minio.Result<DeleteError>> errors = minioClient.removeObjects(
                    RemoveObjectsArgs.builder()
                            .bucket(bucketName)
                            .objects(objects)
                            .build());
            for (io.minio.Result<DeleteError> error : errors) {
                DeleteError e = error.get();
                String key = e.objectName();
                failed.add(key);
                result.addError(key, e.code() + ": " + e.message());
                log.warn("MinIO 批量删除失败: bucket={}, key={}, code={}, message={}",
                        bucketName, key, e.code(), e.message());
            }
        } catch (Exception e) {
            log.error("MinIO removeObjects 失败: bucket={}, keys={}", bucketName, keys, e);
            throw new RuntimeException("MinIO removeObjects failed: " + e.getMessage(), e);
        }
        for (String key : keys) {
            if (!failed.contains(key)) {
                result.addDeleted(key);
            }
        }
        return result;
    }

    @Override
    public ObjectStat copyObject(String srcBucket, String srcKey, String destBucket, String destKey) {
        try {
            ObjectWriteResponse response = minioClient.copyObject(
                    CopyObjectArgs.builder()
                            .bucket(destBucket)
                            .object(destKey)
                            .source(CopySource.builder()
                                    .bucket(srcBucket)
                                    .object(srcKey)
                                    .build())
                            .build());
            return ObjectStat.builder()
                    .etag(response.etag())
                    .lastModified(ZonedDateTime.now())
                    .build();
        } catch (Exception e) {
            log.error("MinIO copyObject 失败: {}/{} -> {}/{}", srcBucket, srcKey, destBucket, destKey, e);
            throw new RuntimeException("MinIO copyObject failed: " + e.getMessage(), e);
        }
    }

    // ===== Multipart =====

    @Override
    public String initiateMultipartUpload(String bucketName, String objectKey) {
        return null;
    }

    @Override
    public String uploadPart(String bucketName, String objectKey, String uploadId,
                             int partNumber, byte[] data, int length) {
        String partObjectKey = String.format("%s/%s/part-%04d", uploadId, objectKey, partNumber);
        try {
            ObjectWriteResponse response = minioClient.putObject(
                    PutObjectArgs.builder()
                            .bucket(bucketName)
                            .object(partObjectKey)
                            .stream(new ByteArrayInputStream(data, 0, length), length, -1)
                            .build());
            return response.etag();
        } catch (Exception e) {
            log.error("MinIO uploadPart 失败: uploadId={}, partNumber={}", uploadId, partNumber, e);
            throw new RuntimeException("MinIO uploadPart failed: " + e.getMessage(), e);
        }
    }

    @Override
    public String completeMultipartUpload(String bucketName, String objectKey, String uploadId,
                                          List<PartInfo> parts) {
        if (parts.size() > 1000) {
            throw new IllegalArgumentException(
                    "MinIO composeObject supports at most 1000 sources, got " + parts.size());
        }

        List<ComposeSource> sources = new ArrayList<>();
        for (PartInfo part : parts) {
            String partObjectKey = String.format("%s/%s/part-%04d", uploadId, objectKey, part.getPartNumber());
            sources.add(ComposeSource.builder()
                    .bucket(bucketName)
                    .object(partObjectKey)
                    .build());
        }

        try {
            ObjectWriteResponse result = minioClient.composeObject(
                    ComposeObjectArgs.builder()
                            .bucket(bucketName)
                            .object(objectKey)
                            .sources(sources)
                            .build());

            for (PartInfo part : parts) {
                String partObjectKey = String.format("%s/%s/part-%04d", uploadId, objectKey, part.getPartNumber());
                try {
                    minioClient.removeObject(RemoveObjectArgs.builder()
                            .bucket(bucketName).object(partObjectKey).build());
                } catch (Exception e) {
                    log.warn("MinIO 清理临时分片失败: {}", partObjectKey, e);
                }
            }

            log.info("MinIO composeObject 完成: bucket={}, objectKey={}, uploadId={}", bucketName, objectKey, uploadId);
            return result.etag();
        } catch (Exception e) {
            log.error("MinIO composeObject 失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new RuntimeException("MinIO composeObject failed: " + e.getMessage(), e);
        }
    }

    @Override
    public void abortMultipartUpload(String bucketName, String objectKey, String uploadId,
                                     List<Integer> partNumbers) {
        for (Integer partNumber : partNumbers) {
            try {
                String partObjectKey = String.format("%s/%s/part-%04d", uploadId, objectKey, partNumber);
                minioClient.removeObject(RemoveObjectArgs.builder()
                        .bucket(bucketName).object(partObjectKey).build());
            } catch (Exception e) {
                log.warn("MinIO 清理分片失败: uploadId={}, partNumber={}", uploadId, partNumber, e);
            }
        }
        log.info("MinIO 分片上传已取消: uploadId={}", uploadId);
    }

    // ===== Pre-signed URL =====

    @Override
    public String presignGetObject(String bucketName, String objectKey, int expirySeconds) {
        try {
            String url = presignMinioClient.getPresignedObjectUrl(
                    GetPresignedObjectUrlArgs.builder()
                            .bucket(bucketName)
                            .object(objectKey)
                            .method(Method.GET)
                            .expiry(expirySeconds, TimeUnit.SECONDS)
                            .build());
            log.debug("MinIO 预签名 GET URL 已生成: bucket={}, objectKey={}, expiry={}s",
                    bucketName, objectKey, expirySeconds);
            return url;
        } catch (Exception e) {
            log.error("MinIO presignGetObject 失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new RuntimeException("MinIO presignGetObject failed: " + e.getMessage(), e);
        }
    }

    @Override
    public String presignPutObject(String bucketName, String objectKey, int expirySeconds) {
        try {
            String url = presignMinioClient.getPresignedObjectUrl(
                    GetPresignedObjectUrlArgs.builder()
                            .bucket(bucketName)
                            .object(objectKey)
                            .method(Method.PUT)
                            .expiry(expirySeconds, TimeUnit.SECONDS)
                            .build());
            log.debug("MinIO 预签名 PUT URL 已生成: bucket={}, objectKey={}, expiry={}s",
                    bucketName, objectKey, expirySeconds);
            return url;
        } catch (Exception e) {
            log.error("MinIO presignPutObject 失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new RuntimeException("MinIO presignPutObject failed: " + e.getMessage(), e);
        }
    }
}
