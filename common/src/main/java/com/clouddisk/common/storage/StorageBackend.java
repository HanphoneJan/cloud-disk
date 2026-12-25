package com.clouddisk.common.storage;

import java.io.InputStream;
import java.util.List;

/**
 * 统一存储后端接口，屏蔽 MinIO / 本地文件系统 / OSS 实现差异
 */
public interface StorageBackend {

    // ===== Bucket 操作 =====

    boolean bucketExists(String bucketName);

    void makeBucket(String bucketName);

    // ===== 对象 CRUD =====

    void putObject(String bucketName, String objectKey, String contentType, InputStream data, long size);

    InputStream getObject(String bucketName, String objectKey);

    ObjectStat statObject(String bucketName, String objectKey);

    void removeObject(String bucketName, String objectKey);

    /**
     * 批量删除对象。返回逐 key 结果：成功项进 deleted，明确失败项进 errors。
     * 整批不可用（连接失败、服务端整体异常）时抛异常，调用方按整批失败处理。
     */
    DeleteResult removeObjects(String bucketName, List<String> keys);

    ObjectStat copyObject(String srcBucket, String srcKey, String destBucket, String destKey);

    // ===== Multipart 操作 =====

    /**
     * 初始化分片上传，返回 uploadId。
     * MinIO/本地：自行生成 UUID v7；OSS：调用 OSS API 获取
     */
    String initiateMultipartUpload(String bucketName, String objectKey);

    /**
     * 上传一个分片，返回 etag
     */
    String uploadPart(String bucketName, String objectKey, String uploadId,
                      int partNumber, byte[] data, int length);

    /**
     * 完成分片上传并合并，返回最终 etag
     */
    String completeMultipartUpload(String bucketName, String objectKey, String uploadId,
                                   List<PartInfo> parts);

    /**
     * 取消分片上传，清理已上传的分片
     * @param partNumbers 已上传的分片号列表，用于清理
     */
    void abortMultipartUpload(String bucketName, String objectKey, String uploadId,
                              List<Integer> partNumbers);

    // ===== Pre-signed URL =====

    /**
     * 生成用于下载对象的预签名 URL
     * @param bucketName bucket 名称
     * @param objectKey  对象键
     * @param expirySeconds URL 有效期（秒）
     * @return 预签名 URL 字符串
     */
    String presignGetObject(String bucketName, String objectKey, int expirySeconds);

    /**
     * 生成用于上传对象的预签名 URL
     * @param bucketName bucket 名称
     * @param objectKey  对象键
     * @param expirySeconds URL 有效期（秒）
     * @return 预签名 URL 字符串
     */
    String presignPutObject(String bucketName, String objectKey, int expirySeconds);

    // ===== 标识 =====

    StorageType getType();
}
