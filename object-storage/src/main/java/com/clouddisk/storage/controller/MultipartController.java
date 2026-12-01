package com.clouddisk.storage.controller;

import com.clouddisk.common.dto.Result;
import com.clouddisk.storage.dto.CompleteMultipartUploadRequest;
import com.clouddisk.common.sigv4.S3RequestMarker;
import com.clouddisk.storage.dto.UploadInitResponse;
import com.clouddisk.storage.util.S3Xml;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.clouddisk.storage.service.MultipartUploadService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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
    private final ObjectMapper objectMapper;

    /**
     * CreateMultipartUpload — 初始化分片上传
     * POST /{bucket}/{*objectKey}?uploads
     */
    @PostMapping(value = "/{bucket}/{*objectKey}", params = "uploads")
    public ResponseEntity<?> createMultipartUpload(
            @PathVariable String bucket,
            @PathVariable String objectKey,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            HttpServletRequest request) {

        String uploadId = multipartUploadService.createMultipartUpload(bucket, objectKey, userId);

        if (S3RequestMarker.isS3(request)) {
            String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<InitiateMultipartUploadResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\">"
                    + "<Bucket>" + bucket + "</Bucket>"
                    + "<Key>" + objectKey + "</Key>"
                    + "<UploadId>" + uploadId + "</UploadId>"
                    + "</InitiateMultipartUploadResult>";
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML).body(xml);
        }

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
    public ResponseEntity<?> completeMultipartUpload(
            @PathVariable String bucket,
            @PathVariable String objectKey,
            @RequestParam String uploadId,
            @RequestBody String rawBody,
            HttpServletRequest request) throws Exception {

        // boto3 给这个接口发 application/octet-stream，Spring 的 XML 转换器选不到，
        // 所以自己判形状再解析
        CompleteMultipartUploadRequest body = S3Xml.looksLikeXml(rawBody)
                ? S3Xml.completeMultipart(rawBody)
                : objectMapper.readValue(rawBody, CompleteMultipartUploadRequest.class);

        UploadInitResponse result = multipartUploadService.completeMultipartUpload(
                bucket, objectKey, uploadId, body);

        if (S3RequestMarker.isS3(request)) {
            String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<CompleteMultipartUploadResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\">"
                    + "<Location>/" + bucket + "/" + objectKey + "</Location>"
                    + "<Bucket>" + bucket + "</Bucket>"
                    + "<Key>" + objectKey + "</Key>"
                    + "<ETag>\"" + result.getEtag() + "\"</ETag>"
                    + "</CompleteMultipartUploadResult>";
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML).body(xml);
        }

        return ResponseEntity.ok(Result.success(result));
    }

    /**
     * AbortMultipartUpload — 取消分片上传
     * DELETE /{bucket}/{objectKey}?uploadId=xxx
     */
    @DeleteMapping(value = "/{bucket}/{*objectKey}", params = "uploadId")
    public ResponseEntity<?> abortMultipartUpload(
            @PathVariable String bucket,
            @PathVariable String objectKey,
            @RequestParam String uploadId,
            HttpServletRequest request) {

        multipartUploadService.abortMultipartUpload(bucket, objectKey, uploadId);
        if (S3RequestMarker.isS3(request)) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(Result.success());
    }

    /**
     * ListParts — 查询已上传分片
     * GET /{bucket}/{objectKey}?uploadId=xxx
     */
    @GetMapping(value = "/{bucket}/{*objectKey}", params = "uploadId")
    public ResponseEntity<?> listParts(
            @PathVariable String bucket,
            @PathVariable String objectKey,
            @RequestParam String uploadId,
            HttpServletRequest request) {

        List<Map<String, Object>> parts = multipartUploadService.listParts(
                bucket, objectKey, uploadId);

        if (S3RequestMarker.isS3(request)) {
            String key = objectKey.startsWith("/") ? objectKey.substring(1) : objectKey;
            StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
                    .append("<ListPartsResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\">")
                    .append("<Bucket>").append(bucket).append("</Bucket>")
                    .append("<Key>").append(key).append("</Key>")
                    .append("<UploadId>").append(uploadId).append("</UploadId>")
                    .append("<MaxParts>1000</MaxParts>")
                    .append("<IsTruncated>false</IsTruncated>");
            for (Map<String, Object> part : parts) {
                xml.append("<Part>")
                        .append("<PartNumber>").append(part.get("PartNumber")).append("</PartNumber>")
                        .append("<LastModified>").append(part.get("LastModified")).append("</LastModified>")
                        .append("<ETag>\"").append(part.get("ETag")).append("\"</ETag>")
                        .append("<Size>").append(part.get("Size")).append("</Size>")
                        .append("</Part>");
            }
            xml.append("</ListPartsResult>");
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML).body(xml.toString());
        }

        return ResponseEntity.ok(Result.success(parts));
    }
}
