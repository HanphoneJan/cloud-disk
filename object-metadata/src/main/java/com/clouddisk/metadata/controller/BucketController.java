package com.clouddisk.metadata.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.clouddisk.common.dto.PageResult;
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
    public ResponseEntity<Result<Void>> createBucket(
            @PathVariable String bucket,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-Cloud-Storage-Type", required = false) String storageType) {

        bucketService.createBucket(bucket, null, storageType, userId);
        return ResponseEntity.status(HttpStatus.CREATED).body(Result.success());
    }

    /**
     * ListBuckets — GET /?pageNum=1&pageSize=20
     */
    @GetMapping("/")
    public ResponseEntity<Result<PageResult<Map<String, String>>>> listBuckets(
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {

        Page<BucketInfo> page = bucketService.listBuckets(userId, pageNum, pageSize);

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
    public ResponseEntity<Result<Void>> deleteBucket(
            @PathVariable String bucket,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {

        ownershipGuard.requireOwner(bucket, userId);
        bucketService.deleteBucket(bucket);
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

        // 查询对象列表
        LambdaQueryWrapper<ObjectInfo> wrapper = new LambdaQueryWrapper<ObjectInfo>()
                .eq(ObjectInfo::getBucketId, bucketInfo.getId())
                .eq(ObjectInfo::getStatus, ObjectInfo.Status.NORMAL)
                .orderByAsc(ObjectInfo::getObjectKey);

        if (prefix != null && !prefix.isBlank()) {
            wrapper.likeRight(ObjectInfo::getObjectKey, prefix);
        }
        Page<ObjectInfo> page = new Page<>(1, maxKeys + 1); // +1 判断是否有更多
        Page<ObjectInfo> resultPage = objectInfoMapper.selectPage(page, wrapper);
        List<ObjectInfo> objects = resultPage.getRecords();
        boolean isTruncated = objects.size() > maxKeys;
        if (isTruncated) {
            objects = objects.subList(0, maxKeys);
        }

        // 构建 S3 标准 XML 响应
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        xml.append("<ListBucketResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\">");
        xml.append("<Name>").append(bucket).append("</Name>");
        if (prefix != null) xml.append("<Prefix>").append(escapeXml(prefix)).append("</Prefix>");
        xml.append("<MaxKeys>").append(maxKeys).append("</MaxKeys>");
        xml.append("<IsTruncated>").append(isTruncated).append("</IsTruncated>");
        xml.append("<KeyCount>").append(objects.size()).append("</KeyCount>");

        // Contents
        for (ObjectInfo obj : objects) {
            xml.append("<Contents>");
            xml.append("<Key>").append(escapeXml(obj.getObjectKey())).append("</Key>");
            xml.append("<LastModified>").append(obj.getUpdatedAt()).append("</LastModified>");
            xml.append("<ETag>\"").append(obj.getEtag()).append("\"</ETag>");
            xml.append("<Size>").append(obj.getSize()).append("</Size>");
            xml.append("<StorageClass>STANDARD</StorageClass>");
            xml.append("</Contents>");
        }

        // NextContinuationToken: 截断时基于分页后的原始列表生成 token
        if (isTruncated) {
            String nextToken = objects.get(objects.size() - 1).getObjectKey();
            xml.append("<NextContinuationToken>").append(escapeXml(nextToken)).append("</NextContinuationToken>");
        }

        // CommonPrefixes (delimiter 机制): 根据分隔符模拟 S3 目录层次结构，将对象按公共前缀分组
        if (delimiter != null && !delimiter.isBlank()) {
            Set<String> prefixes = new TreeSet<>();
            for (ObjectInfo obj : objects) {
                String key = obj.getObjectKey();
                if (prefix != null && !key.startsWith(prefix)) continue;
                String suffix = key.substring(prefix != null ? prefix.length() : 0);
                int delimIdx = suffix.indexOf(delimiter);
                if (delimIdx >= 0) {
                    prefixes.add((prefix != null ? prefix : "") + suffix.substring(0, delimIdx + 1));
                }
            }
            for (String cp : prefixes) {
                xml.append("<CommonPrefixes><Prefix>").append(escapeXml(cp)).append("</Prefix></CommonPrefixes>");
            }
            // 去除已在 CommonPrefixes 中的对象
            objects.removeIf(obj -> prefixes.stream().anyMatch(
                    cp -> obj.getObjectKey().startsWith(cp) && !obj.getObjectKey().equals(cp)));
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
}
