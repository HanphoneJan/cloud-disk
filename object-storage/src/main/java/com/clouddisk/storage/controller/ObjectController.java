package com.clouddisk.storage.controller;

import com.clouddisk.common.dto.Result;
import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.exception.BaseException;
import com.clouddisk.storage.dto.DeleteObjectsRequest;
import com.clouddisk.storage.dto.PresignedUrlResponse;
import com.clouddisk.storage.dto.UploadInitResponse;
import com.clouddisk.storage.service.ObjectService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.InputStream;
import java.net.URI;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequiredArgsConstructor
public class ObjectController {

    private final ObjectService objectService;

    /** PutObject — PUT /{bucket}/{*objectKey} */
    @PutMapping("/{bucket}/{*objectKey}")
    public ResponseEntity<Result<UploadInitResponse>> putObject(
            @PathVariable String bucket,
            @PathVariable String objectKey,
            @RequestHeader(value = "Content-Type", defaultValue = "application/octet-stream") String contentType,
            @RequestHeader(value = "x-cloud-disk-md5", required = false) String md5Hash,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            HttpServletRequest request) throws java.io.IOException {
        UploadInitResponse result = objectService.putObject(
                bucket, objectKey, contentType, request.getInputStream(),
                request.getContentLengthLong(), md5Hash, userId);
        if (result.isInstant()) {
            return ResponseEntity.ok(Result.success(result));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(Result.success(result));
    }

    /**
     * GetObject — 默认返回 302 跳转至预签名 URL。
     * 客户端收到 302 后直连存储后端下载，减轻 Gateway 带宽压力。
     * 不支持预签名的后端（如 Local）自动回退到代理模式（调用下方重载方法）。
     */
    /**
     * GetObject — 默认返回 302 跳转至预签名 URL，不支持时回退到代理模式。
     * 统一返回 StreamingResponseBody，确保 Spring 使用正确的 ReturnValueHandler。
     */
    @GetMapping("/{bucket}/{*objectKey}")
    public ResponseEntity<StreamingResponseBody> getObject(
            @PathVariable String bucket,
            @PathVariable String objectKey) {

        try {
            String url = objectService.getPresignedDownloadUrl(bucket, objectKey, 300);
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(URI.create(url))
                    .body(outputStream -> {}); // 302 时 body 为空
        } catch (UnsupportedOperationException e) {
            log.warn("存储后端不支持预签名 URL，回退到代理下载: bucket={}, objectKey={}", bucket, objectKey);
        }

        // 回退到代理模式
        com.clouddisk.storage.dto.ObjectData data = objectService.getObjectWithMeta(bucket, objectKey);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(
                data.getContentType() != null ? data.getContentType() : "application/octet-stream"));
        headers.set("ETag", data.getEtag());
        headers.setContentLength(data.getSize());
        StreamingResponseBody body = outputStream -> {
            try (InputStream in = data.getInputStream(); outputStream) {
                in.transferTo(outputStream);
            }
        };
        return ResponseEntity.ok().headers(headers).body(body);
    }

    /**
     * GetObject 代理模式 — 显式传 ?proxy 参数时走此路径。
     */
    @GetMapping(value = "/{bucket}/{*objectKey}", params = "proxy")
    public ResponseEntity<StreamingResponseBody> getObjectProxy(
            @PathVariable String bucket,
            @PathVariable String objectKey) {

        com.clouddisk.storage.dto.ObjectData data = objectService.getObjectWithMeta(bucket, objectKey);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(
                data.getContentType() != null ? data.getContentType() : "application/octet-stream"));
        headers.set("ETag", data.getEtag());
        headers.setContentLength(data.getSize());

        StreamingResponseBody body = outputStream -> {
            try (InputStream in = data.getInputStream(); outputStream) {
                in.transferTo(outputStream);
            }
        };
        return ResponseEntity.ok().headers(headers).body(body);
    }

    /** HeadObject — HEAD /{bucket}/{*objectKey} */
    @RequestMapping(method = RequestMethod.HEAD, value = "/{bucket}/{*objectKey}")
    public ResponseEntity<Void> headObject(
            @PathVariable String bucket,
            @PathVariable String objectKey) {
        Map<String, String> meta = objectService.headObject(bucket, objectKey);
        return ResponseEntity.ok()
                .header("ETag", meta.get("ETag"))
                .header("Content-Length", meta.get("Content-Length"))
                .header("Content-Type", meta.get("Content-Type"))
                .header("Last-Modified", meta.get("Last-Modified"))
                .build();
    }

    /** DeleteObject — DELETE /{bucket}/{*objectKey} */
    @DeleteMapping("/{bucket}/{*objectKey}")
    public ResponseEntity<Result<Void>> deleteObject(
            @PathVariable String bucket,
            @PathVariable String objectKey) {
        objectService.deleteObject(bucket, objectKey);
        return ResponseEntity.ok(Result.success());
    }

    /**
     * DeleteObjects — 批量删除
     * POST /{bucket}?delete
     */
    @PostMapping(value = "/{bucket}", params = "delete")
    public ResponseEntity<Result<Map<String, List<String>>>> deleteObjects(
            @PathVariable String bucket,
            @RequestBody DeleteObjectsRequest request) {

        List<String> keys = request.getObjects().stream()
                .map(DeleteObjectsRequest.ObjectKey::getKey)
                .toList();

        List<String> deleted = objectService.deleteObjects(bucket, keys);
        return ResponseEntity.ok(Result.success(Map.of("Deleted", deleted)));
    }

    /**
     * CopyObject — 同 Bucket 内复制
     * PUT /{bucket}/{destKey}?x-copy-source=/{srcBucket}/{srcKey}
     */
    @PutMapping(value = "/{bucket}/{*objectKey}", headers = "x-copy-source")
    public ResponseEntity<Result<Map<String, String>>> copyObject(
            @PathVariable String bucket,
            @PathVariable String objectKey,
            @RequestHeader("x-copy-source") String copySource) {

        // 解析 x-copy-source: /{srcBucket}/{srcKey}
        String path = copySource;
        if (path.startsWith("/")) path = path.substring(1);
        int slashIndex = path.indexOf('/');
        if (slashIndex <= 0) {
            throw new com.clouddisk.common.exception.BaseException(
                    com.clouddisk.common.enums.S3ErrorCode.INVALID_ARGUMENT,
                    "Invalid x-copy-source: " + copySource);
        }
        String srcBucket = path.substring(0, slashIndex);
        String srcKey = path.substring(slashIndex + 1);

        Map<String, String> result = objectService.copyObject(srcBucket, srcKey, bucket, objectKey);
        return ResponseEntity.ok(Result.success(result));
    }

    /**
     * 生成预签名 URL。
     * POST /{bucket}/{*objectKey}?presigned-url
     */
    @PostMapping(value = "/{bucket}/{*objectKey}", params = "presigned-url")
    public ResponseEntity<Result<PresignedUrlResponse>> generatePresignedUrl(
            @PathVariable String bucket,
            @PathVariable String objectKey,
            @RequestParam(defaultValue = "GET") String method,
            @RequestParam(defaultValue = "3600") int expiry) {

        if (!method.equalsIgnoreCase("GET") && !method.equalsIgnoreCase("PUT")) {
            throw new BaseException(S3ErrorCode.INVALID_ARGUMENT,
                    "method must be GET or PUT, got: " + method);
        }

        if (expiry < 1 || expiry > 604800) {
            throw new BaseException(S3ErrorCode.INVALID_ARGUMENT,
                    "expiry must be between 1 and 604800 seconds (7 days), got: " + expiry);
        }

        PresignedUrlResponse response = objectService.generatePresignedUrl(
                bucket, objectKey, method.toUpperCase(), expiry);
        return ResponseEntity.ok(Result.success(response));
    }
}
