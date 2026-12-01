package com.clouddisk.metadata.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.clouddisk.common.dto.PageResult;
import com.clouddisk.common.sigv4.S3RequestMarker;
import com.clouddisk.common.dto.Result;
import com.clouddisk.metadata.entity.BucketInfo;
import com.clouddisk.metadata.entity.ObjectInfo;
import com.clouddisk.metadata.mapper.ObjectInfoMapper;
import com.clouddisk.metadata.service.BucketService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequiredArgsConstructor
public class BucketController {

    private final BucketService bucketService;
    private final ObjectInfoMapper objectInfoMapper;
    private final com.clouddisk.metadata.security.BucketOwnershipGuard ownershipGuard;

    /**
     * CreateBucket — PUT /{bucket}
     */
    @PutMapping("/{bucket}")
    public ResponseEntity<?> createBucket(
            @PathVariable String bucket,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-Cloud-Storage-Type", required = false) String storageType,
            HttpServletRequest request) {

        bucketService.createBucket(bucket, null, storageType, userId);
        if (S3RequestMarker.isS3(request)) {
            return ResponseEntity.ok().build();
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(Result.success());
    }

    /**
     * ListBuckets — GET /?pageNum=1&pageSize=20
     */
    @GetMapping("/")
    public ResponseEntity<?> listBuckets(
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            HttpServletRequest request) {

        Page<BucketInfo> page = bucketService.listBuckets(userId, pageNum, pageSize);

        if (S3RequestMarker.isS3(request)) {
            StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
            xml.append("<ListAllMyBucketsResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\">");
            xml.append("<Owner><ID>").append(userId == null ? "" : userId).append("</ID></Owner>");
            xml.append("<Buckets>");
            for (BucketInfo b : page.getRecords()) {
                xml.append("<Bucket><Name>").append(escapeXml(b.getBucketName())).append("</Name>")
                        .append("<CreationDate>")
                        .append(b.getCreatedAt() == null ? "" : b.getCreatedAt())
                        .append("</CreationDate></Bucket>");
            }
            xml.append("</Buckets></ListAllMyBucketsResult>");
            return ResponseEntity.ok()
                    .contentType(org.springframework.http.MediaType.APPLICATION_XML)
                    .body(xml.toString());
        }

        List<Map<String, String>> bucketList = page.getRecords().stream()
                .map(b -> {
                    long objectCount = objectInfoMapper.countByBucketId(b.getId());
                    long totalSize = objectInfoMapper.sumSizeByBucketId(b.getId());
                    Map<String, String> m = new HashMap<>();
                    m.put("Name", b.getBucketName());
                    m.put("CreationDate", b.getCreatedAt() != null ? b.getCreatedAt().toString() : "");
                    m.put("ObjectCount", String.valueOf(objectCount));
                    m.put("TotalSize", String.valueOf(totalSize));
                    m.put("StorageType", b.getStorageType() != null ? b.getStorageType() : "");
                    return m;
                })
                .collect(Collectors.toList());

        PageResult<Map<String, String>> result = new PageResult<>(
                bucketList, page.getTotal(), page.getCurrent(), page.getSize());
        return ResponseEntity.ok(Result.success(result));
    }

    /**
     * DeleteBucket — DELETE /{bucket}
     */
    @DeleteMapping("/{bucket}")
    public ResponseEntity<?> deleteBucket(
            @PathVariable String bucket,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            HttpServletRequest request) {

        ownershipGuard.requireOwner(bucket, userId);
        bucketService.deleteBucket(bucket);
        if (S3RequestMarker.isS3(request)) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(Result.success());
    }

    /**
     * HeadBucket — HEAD /{bucket}
     */
    @RequestMapping(value = "/{bucket}", method = RequestMethod.HEAD)
    public ResponseEntity<Void> headBucket(
            @PathVariable String bucket,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {

        ownershipGuard.requireOwner(bucket, userId);
        return ResponseEntity.ok().build();
    }

    /**
     * ListObjectsV2 — GET /{bucket}?list-type=2&prefix=&delimiter=&max-keys=&continuation-token=
     */
    @GetMapping(value = "/{bucket}", params = "list-type=2")
    public ResponseEntity<String> listObjectsV2(
            @PathVariable String bucket,
            @RequestParam(required = false) String prefix,
            @RequestParam(required = false) String delimiter,
            @RequestParam(value = "max-keys", defaultValue = "1000") int maxKeys, // BusinessConstants.DEFAULT_MAX_KEYS
            @RequestParam(value = "continuation-token", required = false) String continuationToken,
            @RequestHeader(value = "Accept", defaultValue = "application/xml") String accept,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {

        // 查询 Bucket（同时校验归属）
        BucketInfo bucketInfo = ownershipGuard.requireOwner(bucket, userId);

        // S3 客户端的 key 不含前导斜杠，库里存的是带斜杠的（/dir/a.txt）。
        // 查询时补齐、输出时去掉，客户端不需要知道这个内部约定。
        String dbPrefix = prefix;
        if (prefix != null && !prefix.isEmpty() && !prefix.startsWith("/")) {
            dbPrefix = "/" + prefix;
        }

        LambdaQueryWrapper<ObjectInfo> wrapper = new LambdaQueryWrapper<ObjectInfo>()
                .eq(ObjectInfo::getBucketId, bucketInfo.getId())
                .eq(ObjectInfo::getStatus, ObjectInfo.Status.NORMAL)
                .orderByAsc(ObjectInfo::getObjectKey);

        if (dbPrefix != null && !dbPrefix.isBlank()) {
            wrapper.likeRight(ObjectInfo::getObjectKey, dbPrefix);
        }
        if (continuationToken != null && !continuationToken.isBlank()) {
            String dbToken = continuationToken.startsWith("/")
                    ? continuationToken : "/" + continuationToken;
            wrapper.gt(ObjectInfo::getObjectKey, dbToken);
        }
        Page<ObjectInfo> page = new Page<>(1, maxKeys + 1); // +1 判断是否有更多
        Page<ObjectInfo> resultPage = objectInfoMapper.selectPage(page, wrapper);
        List<ObjectInfo> objects = resultPage.getRecords();
        boolean isTruncated = objects.size() > maxKeys;
        if (isTruncated) {
            objects = objects.subList(0, maxKeys);
        }

        // delimiter 语义：目录项只出现在 CommonPrefixes 里，不能再混进 Contents
        Set<String> visiblePrefixes = new TreeSet<>();
        Set<String> dbPrefixes = new TreeSet<>();
        String visiblePrefix = prefix == null ? "" : prefix;
        if (delimiter != null && !delimiter.isBlank()) {
            for (ObjectInfo obj : objects) {
                String visibleKey = s3Key(obj.getObjectKey());
                if (!visibleKey.startsWith(visiblePrefix)) {
                    continue;
                }
                String suffix = visibleKey.substring(visiblePrefix.length());
                int delimIdx = suffix.indexOf(delimiter);
                if (delimIdx >= 0) {
                    String cp = visiblePrefix + suffix.substring(0, delimIdx + 1);
                    visiblePrefixes.add(cp);
                    dbPrefixes.add("/" + cp);
                }
            }
            objects.removeIf(obj -> dbPrefixes.stream().anyMatch(
                    cp -> obj.getObjectKey().startsWith(cp) && !obj.getObjectKey().equals(cp)));
        }

        // 构建 S3 标准 XML 响应
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        xml.append("<ListBucketResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\">");
        xml.append("<Name>").append(bucket).append("</Name>");
        if (prefix != null) xml.append("<Prefix>").append(escapeXml(prefix)).append("</Prefix>");
        xml.append("<MaxKeys>").append(maxKeys).append("</MaxKeys>");
        xml.append("<IsTruncated>").append(isTruncated).append("</IsTruncated>");
        xml.append("<KeyCount>").append(objects.size() + visiblePrefixes.size()).append("</KeyCount>");

        for (ObjectInfo obj : objects) {
            xml.append("<Contents>");
            xml.append("<Key>").append(escapeXml(s3Key(obj.getObjectKey()))).append("</Key>");
            xml.append("<LastModified>").append(obj.getUpdatedAt()).append("</LastModified>");
            xml.append("<ETag>\"").append(obj.getEtag()).append("\"</ETag>");
            xml.append("<Size>").append(obj.getSize()).append("</Size>");
            xml.append("<StorageClass>STANDARD</StorageClass>");
            xml.append("</Contents>");
        }

        // 截断时给一个不透明的续页 token（客户端原样带回即可）
        if (isTruncated && !objects.isEmpty()) {
            String nextToken = objects.get(objects.size() - 1).getObjectKey();
            xml.append("<NextContinuationToken>").append(escapeXml(nextToken))
                    .append("</NextContinuationToken>");
        }

        for (String cp : visiblePrefixes) {
            xml.append("<CommonPrefixes><Prefix>").append(escapeXml(cp))
                    .append("</Prefix></CommonPrefixes>");
        }

        xml.append("</ListBucketResult>");

        return ResponseEntity.ok()
                .header("Content-Type", "application/xml")
                .body(xml.toString());
    }

    /**
     * JSON 格式文件列表（给 Admin UI 使用）
     * GET /admin/objects?bucketName=&prefix=&delimiter=&maxKeys=&continuationToken=
     */
    @GetMapping("/admin/objects")
    public Result<Map<String, Object>> listObjectsJson(
            @RequestParam(required = true) String bucketName,
            @RequestParam(required = false) String prefix,
            @RequestParam(required = false) String delimiter,
            @RequestParam(defaultValue = "1000") int maxKeys,
            @RequestParam(value = "continuationToken", required = false) String continuationToken,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {

        BucketInfo bucketInfo = ownershipGuard.requireOwner(bucketName, userId);

        LambdaQueryWrapper<ObjectInfo> wrapper = new LambdaQueryWrapper<ObjectInfo>()
                .eq(ObjectInfo::getBucketId, bucketInfo.getId())
                .eq(ObjectInfo::getStatus, ObjectInfo.Status.NORMAL)
                .orderByAsc(ObjectInfo::getObjectKey);

        if (prefix != null && !prefix.isBlank()) {
            wrapper.likeRight(ObjectInfo::getObjectKey, prefix);
        }
        if (continuationToken != null && !continuationToken.isBlank()) {
            wrapper.gt(ObjectInfo::getObjectKey, continuationToken);
        }
        Page<ObjectInfo> page = new Page<>(1, maxKeys + 1);
        Page<ObjectInfo> resultPage = objectInfoMapper.selectPage(page, wrapper);
        List<ObjectInfo> objects = resultPage.getRecords();
        boolean isTruncated = objects.size() > maxKeys;
        if (isTruncated) {
            objects = objects.subList(0, maxKeys);
        }

        // 构建响应
        List<Map<String, Object>> contents = objects.stream().map(obj -> {
            Map<String, Object> m = new HashMap<>();
            m.put("id", obj.getId());
            m.put("key", obj.getObjectKey());
            m.put("size", obj.getSize());
            m.put("etag", obj.getEtag());
            m.put("contentType", obj.getContentType());
            m.put("lastModified", obj.getUpdatedAt() != null ? obj.getUpdatedAt().toString() : null);
            return m;
        }).collect(Collectors.toList());

        // 文件夹（delimiter 机制）
        List<String> folders = new ArrayList<>();
        if (delimiter != null && !delimiter.isBlank()) {
            Set<String> prefixSet = new TreeSet<>();
            for (ObjectInfo obj : objects) {
                String key = obj.getObjectKey();
                if (prefix != null && !key.startsWith(prefix)) continue;
                String suffix = key.substring(prefix != null ? prefix.length() : 0);
                int delimIdx = suffix.indexOf(delimiter);
                if (delimIdx >= 0) {
                    prefixSet.add((prefix != null ? prefix : "") + suffix.substring(0, delimIdx + 1));
                }
            }
            folders.addAll(prefixSet);
            // 使用 ArrayList 替代可能不可修改的列表
            objects = new ArrayList<>(objects);
            final List<String> finalFolders = folders;
            objects.removeIf(obj -> finalFolders.stream().anyMatch(
                    f -> obj.getObjectKey().startsWith(f) && !obj.getObjectKey().equals(f)));
        }

        Map<String, Object> result = new HashMap<>();
        result.put("files", contents);
        result.put("folders", folders);
        result.put("isTruncated", isTruncated);
        if (isTruncated) {
            String nextToken = objects.isEmpty() ? (continuationToken != null ? continuationToken : prefix)
                    : objects.get(objects.size() - 1).getObjectKey();
            result.put("nextContinuationToken", nextToken);
        }
        return Result.success(result);
    }

    private String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    /** 库里带前导斜杠、S3 客户端不带，输出时统一去掉。 */
    private static String s3Key(String objectKey) {
        if (objectKey == null) {
            return "";
        }
        return objectKey.startsWith("/") ? objectKey.substring(1) : objectKey;
    }
}
