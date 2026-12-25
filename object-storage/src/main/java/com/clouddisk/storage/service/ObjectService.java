package com.clouddisk.storage.service;

import com.clouddisk.common.storage.DeleteResult;
import com.clouddisk.storage.dto.PresignedUrlResponse;
import com.clouddisk.storage.dto.UploadInitResponse;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import com.clouddisk.storage.dto.ObjectData;

public interface ObjectService {
    UploadInitResponse putObject(String bucketName, String objectKey,
            String contentType, InputStream inputStream, long size,
            String md5Hash, Long userId);

    InputStream getObject(String bucketName, String objectKey);

    /**
     * 获取对象数据 + 元数据（合并 getObject + headObject 为单次 statObject + getObject）
     */
    ObjectData getObjectWithMeta(String bucketName, String objectKey);

    Map<String, String> headObject(String bucketName, String objectKey);

    void deleteObject(String bucketName, String objectKey);

    DeleteResult deleteObjects(String bucketName, List<String> keys);

    Map<String, String> copyObject(String srcBucket, String srcKey, String destBucket, String destKey,
            Long userId);

    /**
     * 生成预签名 URL
     */
    PresignedUrlResponse generatePresignedUrl(String bucketName, String objectKey,
            String method, int expirySeconds);

    /**
     * 获取对象的预签名下载 URL（用于 302 跳转下载）。
     * @throws UnsupportedOperationException 如果存储后端不支持预签名 URL（如 LOCAL）
     */
    String getPresignedDownloadUrl(String bucketName, String objectKey, int expirySeconds);
}
