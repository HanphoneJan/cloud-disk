package com.clouddisk.storage.controller;

import com.clouddisk.common.dto.Result;
import com.clouddisk.storage.dto.CompleteMultipartUploadRequest;
import com.clouddisk.storage.dto.UploadInitResponse;
import com.clouddisk.storage.service.MultipartUploadService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Multipart Upload REST 控制器
 * S3 标准分片上传 API
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class MultipartController {

    private final MultipartUploadService multipartUploadService;

    /**
     * CreateMultipartUpload — 初始化分片上传
     * POST /{bucket}/{*objectKey}?uploads
     */
    @PostMapping(value = "/{bucket}/{*objectKey}", params = "uploads")
    public ResponseEntity<Result<Map<String, String>>> createMultipartUpload(
            @PathVariable String bucket,
            @PathVariable String objectKey,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {

        String uploadId = multipartUploadService.createMultipartUpload(bucket, objectKey, userId);

        Map<String, String> response = Map.of(
                "uploadId", uploadId,
                "bucket", bucket,
                "key", objectKey);

        return ResponseEntity.status(HttpStatus.CREATED).body(Result.success(response));
    }

    /**
     * UploadPart — 上传分片
     * PUT /{bucket}/{*objectKey}?partNumber=N&uploadId=xxx
     */
    @PutMapping(value = "/{bucket}/{*objectKey}", params = {"partNumber", "uploadId"})
    public ResponseEntity<Void> uploadPart(
            @PathVariable String bucket,
            @PathVariable String objectKey,
            @RequestParam int partNumber,
            @RequestParam String uploadId,
            HttpServletRequest request) throws Exception {

        long contentLength = request.getContentLengthLong();
        if (contentLength > 5L * 1024 * 1024 * 1024) { // 5 GiB max per part (S3 limit)
            throw new IllegalArgumentException("Part exceeds 5 GiB limit");
        }

        // 流式读取而非 readAllBytes
        byte[] data;
        try (var in = request.getInputStream()) {
            if (contentLength > 0) {
                data = new byte[(int) contentLength];
                int offset = 0;
                while (offset < data.length) {
                    int read = in.read(data, offset, data.length - offset);
                    if (read == -1) break;
                    offset += read;
                }
            } else {
                data = in.readAllBytes();
            }
        }

        String etag = multipartUploadService.uploadPart(
                bucket, objectKey, uploadId, partNumber, data, data.length);

        return ResponseEntity.ok()
                .header("ETag", "\"" + etag + "\"")
                .build();
    }

    /**
     * CompleteMultipartUpload — 完成分片上传
     * POST /{bucket}/{objectKey}?uploadId=xxx
     */
    @PostMapping(value = "/{bucket}/{*objectKey}", params = "uploadId")
    public ResponseEntity<Result<UploadInitResponse>> completeMultipartUpload(
            @PathVariable String bucket,
            @PathVariable String objectKey,
            @RequestParam String uploadId,
            @RequestBody CompleteMultipartUploadRequest request) throws Exception {

        UploadInitResponse result = multipartUploadService.completeMultipartUpload(
                bucket, objectKey, uploadId, request);

        return ResponseEntity.ok(Result.success(result));
    }

    /**
     * AbortMultipartUpload — 取消分片上传
     * DELETE /{bucket}/{objectKey}?uploadId=xxx
     */
    @DeleteMapping(value = "/{bucket}/{*objectKey}", params = "uploadId")
    public ResponseEntity<Result<Void>> abortMultipartUpload(
            @PathVariable String bucket,
            @PathVariable String objectKey,
            @RequestParam String uploadId) {

        multipartUploadService.abortMultipartUpload(bucket, objectKey, uploadId);
        return ResponseEntity.ok(Result.success());
    }

    /**
     * ListParts — 查询已上传分片
     * GET /{bucket}/{objectKey}?uploadId=xxx
     */
    @GetMapping(value = "/{bucket}/{*objectKey}", params = "uploadId")
    public ResponseEntity<Result<List<Map<String, Object>>>> listParts(
            @PathVariable String bucket,
            @PathVariable String objectKey,
            @RequestParam String uploadId) {

        List<Map<String, Object>> parts = multipartUploadService.listParts(
                bucket, objectKey, uploadId);
        return ResponseEntity.ok(Result.success(parts));
    }
}
