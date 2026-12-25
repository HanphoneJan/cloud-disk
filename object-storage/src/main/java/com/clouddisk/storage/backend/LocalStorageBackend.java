package com.clouddisk.storage.backend;

import com.clouddisk.common.storage.DeleteResult;
import com.clouddisk.common.storage.ObjectStat;
import com.clouddisk.common.storage.PartInfo;
import com.clouddisk.common.storage.StorageBackend;
import com.clouddisk.common.storage.StorageType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

@Slf4j
@Component
public class LocalStorageBackend implements StorageBackend {

    @Value("${storage.local.base-path:./data}")
    private String basePath;

    @Override
    public StorageType getType() {
        return StorageType.LOCAL;
    }

    // ===== Bucket =====

    @Override
    public boolean bucketExists(String bucketName) {
        return Files.isDirectory(getBucketPath(bucketName));
    }

    @Override
    public void makeBucket(String bucketName) {
        try {
            Files.createDirectories(getBucketPath(bucketName));
            log.info("本地 Bucket 已创建: {}", bucketName);
        } catch (IOException e) {
            log.error("本地 makeBucket 失败: bucket={}", bucketName, e);
            throw new RuntimeException("Local makeBucket failed: " + e.getMessage(), e);
        }
    }

    // ===== CRUD =====

    @Override
    public void putObject(String bucketName, String objectKey, String contentType, InputStream data, long size) {
        Path objectPath = getObjectPath(bucketName, objectKey);
        try {
            Files.createDirectories(objectPath.getParent());
            Files.copy(data, objectPath, StandardCopyOption.REPLACE_EXISTING);
            log.debug("本地 putObject: {}", objectPath);
        } catch (IOException e) {
            log.error("本地 putObject 失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new RuntimeException("Local putObject failed: " + e.getMessage(), e);
        }
    }

    @Override
    public InputStream getObject(String bucketName, String objectKey) {
        try {
            return Files.newInputStream(getObjectPath(bucketName, objectKey));
        } catch (IOException e) {
            log.error("本地 getObject 失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new RuntimeException("Local getObject failed: " + e.getMessage(), e);
        }
    }

    @Override
    public ObjectStat statObject(String bucketName, String objectKey) {
        Path objectPath = getObjectPath(bucketName, objectKey);
        try {
            BasicFileAttributes attr = Files.readAttributes(objectPath, BasicFileAttributes.class);
            String etag = computeMD5(objectPath);
            String contentType = Files.probeContentType(objectPath);
            return ObjectStat.builder()
                    .etag(etag)
                    .size(attr.size())
                    .contentType(contentType != null ? contentType : "application/octet-stream")
                    .lastModified(ZonedDateTime.ofInstant(attr.lastModifiedTime().toInstant(), ZoneId.systemDefault()))
                    .build();
        } catch (IOException e) {
            log.error("本地 statObject 失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new RuntimeException("Local statObject failed: " + e.getMessage(), e);
        }
    }

    @Override
    public void removeObject(String bucketName, String objectKey) {
        try {
            Files.deleteIfExists(getObjectPath(bucketName, objectKey));
        } catch (IOException e) {
            log.error("本地 removeObject 失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new RuntimeException("Local removeObject failed: " + e.getMessage(), e);
        }
    }

    @Override
    public DeleteResult removeObjects(String bucketName, List<String> keys) {
        DeleteResult result = new DeleteResult();
        for (String key : keys) {
            try {
                Files.deleteIfExists(getObjectPath(bucketName, key));
                result.addDeleted(key);
            } catch (IOException e) {
                result.addError(key, e.getMessage());
                log.warn("本地批量删除失败: bucket={}, key={}", bucketName, key, e);
            }
        }
        return result;
    }

    @Override
    public ObjectStat copyObject(String srcBucket, String srcKey, String destBucket, String destKey) {
        Path srcPath = getObjectPath(srcBucket, srcKey);
        Path destPath = getObjectPath(destBucket, destKey);
        try {
            Files.createDirectories(destPath.getParent());
            Files.copy(srcPath, destPath, StandardCopyOption.REPLACE_EXISTING);
            return statObject(destBucket, destKey);
        } catch (IOException e) {
            log.error("本地 copyObject 失败: {}/{} -> {}/{}", srcBucket, srcKey, destBucket, destKey, e);
            throw new RuntimeException("Local copyObject failed: " + e.getMessage(), e);
        }
    }

    // ===== Multipart =====

    @Override
    public String initiateMultipartUpload(String bucketName, String objectKey) {
        // 返回 null，由调用方自行生成 uploadId
        return null;
    }

    @Override
    public String uploadPart(String bucketName, String objectKey, String uploadId,
                             int partNumber, byte[] data, int length) {
        Path partPath = getPartPath(bucketName, uploadId, partNumber);
        try {
            Files.createDirectories(partPath.getParent());
            Files.write(partPath, Arrays.copyOf(data, length));
            return computeMD5(partPath);
        } catch (IOException e) {
            log.error("本地 uploadPart 失败: uploadId={}, partNumber={}", uploadId, partNumber, e);
            throw new RuntimeException("Local uploadPart failed: " + e.getMessage(), e);
        }
    }

    @Override
    public String completeMultipartUpload(String bucketName, String objectKey, String uploadId,
                                          List<PartInfo> parts) {
        Path objectPath = getObjectPath(bucketName, objectKey);
        try {
            Files.createDirectories(objectPath.getParent());
            try (FileChannel dest = FileChannel.open(objectPath,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                for (PartInfo part : parts) {
                    Path partPath = getPartPath(bucketName, uploadId, part.getPartNumber());
                    try (FileChannel src = FileChannel.open(partPath, StandardOpenOption.READ)) {
                        src.transferTo(0, src.size(), dest);
                    }
                    // 清理分片
                    Files.deleteIfExists(partPath);
                }
            }
            // 清理 upload 目录
            deleteUploadDir(bucketName, uploadId);

            log.info("本地分片合并完成: bucket={}, objectKey={}, uploadId={}", bucketName, objectKey, uploadId);
            return computeMD5(objectPath);
        } catch (IOException e) {
            log.error("本地 completeMultipartUpload 失败: bucket={}, objectKey={}", bucketName, objectKey, e);
            throw new RuntimeException("Local completeMultipartUpload failed: " + e.getMessage(), e);
        }
    }

    @Override
    public void abortMultipartUpload(String bucketName, String objectKey, String uploadId,
                                     List<Integer> partNumbers) {
        for (Integer partNumber : partNumbers) {
            try {
                Files.deleteIfExists(getPartPath(bucketName, uploadId, partNumber));
            } catch (IOException e) {
                log.warn("本地清理分片失败: uploadId={}, partNumber={}", uploadId, partNumber, e);
            }
        }
        deleteUploadDir(bucketName, uploadId);
        log.info("本地分片上传已取消: uploadId={}", uploadId);
    }

    // ===== Pre-signed URL =====

    @Override
    public String presignGetObject(String bucketName, String objectKey, int expirySeconds) {
        throw new UnsupportedOperationException("Pre-signed URLs are not supported for local storage");
    }

    @Override
    public String presignPutObject(String bucketName, String objectKey, int expirySeconds) {
        throw new UnsupportedOperationException("Pre-signed URLs are not supported for local storage");
    }

    // ===== Helper =====

    private Path getBasePath() {
        return Path.of(basePath).toAbsolutePath().normalize();
    }

    private Path getBucketPath(String bucketName) {
        return getBasePath().resolve(bucketName);
    }

    private Path getObjectPath(String bucketName, String objectKey) {
        return getBucketPath(bucketName).resolve(objectKey);
    }

    private Path getPartPath(String bucketName, String uploadId, int partNumber) {
        return getBasePath().resolve(bucketName).resolve(uploadId)
                .resolve(String.format("part-%04d", partNumber));
    }

    private void deleteUploadDir(String bucketName, String uploadId) {
        Path uploadDir = getBasePath().resolve(bucketName).resolve(uploadId);
        try {
            if (Files.exists(uploadDir)) {
                try (Stream<Path> files = Files.list(uploadDir)) {
                    files.forEach(p -> {
                        try { Files.deleteIfExists(p); } catch (IOException e) {
                            log.warn("本地清理临时文件失败: {}", p, e);
                        }
                    });
                }
                Files.deleteIfExists(uploadDir);
            }
        } catch (IOException e) {
            log.warn("本地清理 upload 目录失败: {}", uploadDir, e);
        }
    }

    private String computeMD5(Path filePath) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            try (InputStream is = Files.newInputStream(filePath)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) != -1) {
                    md.update(buf, 0, n);
                }
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("MD5 not available", e);
        }
    }
}
