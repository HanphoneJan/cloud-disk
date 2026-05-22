package com.clouddisk.storage.service;

import com.clouddisk.storage.dto.UploadInitResponse;
import com.clouddisk.storage.dto.CompleteMultipartUploadRequest;

import java.util.List;
import java.util.Map;

/**
 * Multipart Upload 服务接口
 * S3 标准分片上传三步流程
 */
public interface MultipartUploadService {

    /**
     * 初始化分片上传
     * POST /{bucket}/{objectKey}?uploads
     * @return uploadId (UUID v7)
     */
    String createMultipartUpload(String bucketName, String objectKey, Long userId);

    /**
     * 上传分片
     * PUT /{bucket}/{objectKey}?partNumber=N&uploadId=xxx
     * @return 分片 ETag
     */
    String uploadPart(String bucketName, String objectKey, String uploadId,
            int partNumber, byte[] data, int length) throws Exception;

    /**
     * 完成分片上传
     * POST /{bucket}/{objectKey}?uploadId=xxx
     */
    UploadInitResponse completeMultipartUpload(String bucketName, String objectKey,
            String uploadId, CompleteMultipartUploadRequest request) throws Exception;

    /**
     * 取消分片上传
     * DELETE /{bucket}/{objectKey}?uploadId=xxx
     */
    void abortMultipartUpload(String bucketName, String objectKey, String uploadId);

    /**
     * 列出已上传分片
     * GET /{bucket}/{objectKey}?uploadId=xxx
     */
    List<Map<String, Object>> listParts(String bucketName, String objectKey, String uploadId);
}
