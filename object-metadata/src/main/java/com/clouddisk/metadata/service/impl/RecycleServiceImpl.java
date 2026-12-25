package com.clouddisk.metadata.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.clouddisk.common.constant.BusinessConstants;
import com.clouddisk.common.exception.BaseException;
import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.metadata.dto.InternalBatchDeleteResponse;
import com.clouddisk.metadata.entity.BucketInfo;
import com.clouddisk.metadata.entity.ObjectInfo;
import com.clouddisk.metadata.mapper.BucketInfoMapper;
import com.clouddisk.metadata.mapper.ObjectInfoMapper;
import com.clouddisk.metadata.service.RecycleService;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class RecycleServiceImpl implements RecycleService {

    /** 批量调用 object-storage 时每片的 key 数量；与清理任务单批 100 条对齐，读取超时按一片计 */
    private static final int STORAGE_DELETE_CHUNK_SIZE = 100;

    private final ObjectInfoMapper objectInfoMapper;
    private final BucketInfoMapper bucketInfoMapper;
    private final RestTemplate restTemplate;

    @Override
    public com.baomidou.mybatisplus.extension.plugins.pagination.Page<ObjectInfo> listRecycled(Long bucketId, Long userId, int pageNum, int pageSize) {
        // 获取用户拥有的 bucket 列表，用于权限过滤
        List<Long> userBucketIds = bucketInfoMapper.selectList(
                        new LambdaQueryWrapper<BucketInfo>()
                                .eq(BucketInfo::getOwnerUserId, userId))
                .stream().map(BucketInfo::getId).toList();

        if (userBucketIds.isEmpty()) {
            com.baomidou.mybatisplus.extension.plugins.pagination.Page<ObjectInfo> emptyPage =
                    new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(pageNum, pageSize);
            emptyPage.setRecords(List.of());
            emptyPage.setTotal(0);
            return emptyPage;
        }

        LambdaQueryWrapper<ObjectInfo> wrapper = new LambdaQueryWrapper<ObjectInfo>()
                .eq(ObjectInfo::getStatus, ObjectInfo.Status.RECYCLED)
                .in(ObjectInfo::getBucketId, userBucketIds);
        if (bucketId != null) {
            wrapper.eq(ObjectInfo::getBucketId, bucketId);
        }
        wrapper.orderByDesc(ObjectInfo::getUpdatedAt);

        return objectInfoMapper.selectPage(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(pageNum, pageSize), wrapper);
    }

    @Override
    public void restoreObject(Long objectId, Long bucketId, Long userId) {
        BucketInfo bucket = bucketInfoMapper.selectById(bucketId);
        if (bucket == null || bucket.getOwnerUserId() == null
                || !bucket.getOwnerUserId().equals(userId)) {
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "Access Denied.");
        }
        ObjectInfo obj = objectInfoMapper.selectOne(
                new LambdaQueryWrapper<ObjectInfo>()
                        .eq(ObjectInfo::getId, objectId)
                        .eq(ObjectInfo::getBucketId, bucketId));
        if (obj != null && obj.getStatus() == ObjectInfo.Status.RECYCLED) {
            objectInfoMapper.update(null,
                    new LambdaUpdateWrapper<ObjectInfo>()
                            .eq(ObjectInfo::getId, objectId)
                            .eq(ObjectInfo::getBucketId, bucketId)
                            .set(ObjectInfo::getStatus, ObjectInfo.Status.NORMAL)
                            .set(ObjectInfo::getUpdatedAt, LocalDateTime.now()));
            log.info("对象已从回收站恢复: id={}, key={}", objectId, obj.getObjectKey());
        }
    }

    /**
     * 回收站过期清理 —— XXL-Job 调度，建议每天凌晨 3 点执行
     * 将超过 30 天的 RECYCLED 对象标记为 DELETED，并物理删除存储文件
     * 采用分页批处理，避免一次性加载大量数据导致 OOM；每批按 Bucket 分组批量调 object-storage
     */
    @Override
    @XxlJob("recycleCleanupHandler")
    public void cleanExpiredObjects() {
        LocalDateTime threshold = LocalDateTime.now().minusDays(BusinessConstants.RECYCLE_RETENTION_DAYS);
        int batchSize = 100;
        int processed = 0;

        while (true) {
            LambdaQueryWrapper<ObjectInfo> wrapper = new LambdaQueryWrapper<ObjectInfo>()
                    .eq(ObjectInfo::getStatus, ObjectInfo.Status.RECYCLED)
                    .lt(ObjectInfo::getUpdatedAt, threshold)
                    .last("LIMIT " + batchSize);

            List<ObjectInfo> expired = objectInfoMapper.selectList(wrapper);
            if (expired.isEmpty()) {
                break;
            }

            log.info("回收站过期清理: 本批次 {} 个过期对象", expired.size());
            int failed = 0;

            Map<Long, List<ObjectInfo>> byBucket = new LinkedHashMap<>();
            for (ObjectInfo obj : expired) {
                byBucket.computeIfAbsent(obj.getBucketId(), k -> new ArrayList<>()).add(obj);
            }

            for (Map.Entry<Long, List<ObjectInfo>> entry : byBucket.entrySet()) {
                BucketInfo bucket = bucketInfoMapper.selectById(entry.getKey());
                List<ObjectInfo> group = entry.getValue();
                Map<String, String> deleteFailures = bucket == null
                        ? Map.of()
                        : deleteStorageObjects(bucket.getBucketName(),
                                group.stream().map(ObjectInfo::getObjectKey).toList());

                for (ObjectInfo obj : group) {
                    if (deleteFailures.containsKey(obj.getObjectKey())) {
                        log.error("回收站清理: 物理删除文件失败, 稍后重试: bucket={}, key={}, reason={}",
                                obj.getBucketId(), obj.getObjectKey(), deleteFailures.get(obj.getObjectKey()));
                        failed++;
                        continue;
                    }

                    objectInfoMapper.update(null,
                            new LambdaUpdateWrapper<ObjectInfo>()
                                    .eq(ObjectInfo::getId, obj.getId())
                                    .set(ObjectInfo::getStatus, ObjectInfo.Status.DELETED));

                    objectInfoMapper.delete(
                            new LambdaQueryWrapper<ObjectInfo>()
                                    .eq(ObjectInfo::getId, obj.getId())
                                    .eq(ObjectInfo::getBucketId, obj.getBucketId()));
                    log.info("回收站对象已过期清理: id={}, key={}", obj.getId(), obj.getObjectKey());
                    processed++;
                }
            }

            if (expired.size() < batchSize || failed == expired.size()) {
                break;
            }
        }

        if (processed > 0) {
            log.info("回收站过期清理完成: 共处理 {} 个对象", processed);
        }
    }

    @Override
    public void permanentDelete(Long objectId, Long bucketId, Long userId) {
        ObjectInfo obj = objectInfoMapper.selectOne(
                new LambdaQueryWrapper<ObjectInfo>()
                        .eq(ObjectInfo::getId, objectId)
                        .eq(ObjectInfo::getBucketId, bucketId));
        if (obj == null || obj.getStatus() != ObjectInfo.Status.RECYCLED) {
            throw new IllegalArgumentException("对象不在回收站中");
        }

        // 验证权限：检查 bucket 所有权
        BucketInfo bucket = bucketInfoMapper.selectById(obj.getBucketId());
        if (bucket == null || !bucket.getOwnerUserId().equals(userId)) {
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "无权删除此对象");
        }

        // 调用 object-storage 删除 MinIO 文件（404 视为文件已不存在，其它错误不删索引）
        try {
            deleteStorageObject(bucket.getBucketName(), obj.getObjectKey());
        } catch (Exception e) {
            log.error("调用 object-storage 删除文件失败: bucket={}, key={}",
                    bucket.getBucketName(), obj.getObjectKey(), e);
            throw new BaseException(S3ErrorCode.INTERNAL_ERROR, "删除文件失败");
        }

        // 删除 DB 记录（带 bucketId 确保路由到正确分片）
        objectInfoMapper.delete(
                new LambdaQueryWrapper<ObjectInfo>()
                        .eq(ObjectInfo::getId, objectId)
                        .eq(ObjectInfo::getBucketId, bucketId));
        log.info("对象已永久删除: id={}, bucket={}, key={}", objectId, bucket.getBucketName(), obj.getObjectKey());
    }

    @Override
    public void emptyRecycleBin(Long userId) {
        // 查询所有属于该用户的、状态为 RECYCLED 的对象
        List<BucketInfo> userBuckets = bucketInfoMapper.selectList(
                new LambdaQueryWrapper<BucketInfo>()
                        .eq(BucketInfo::getOwnerUserId, userId));

        int deleted = 0;
        for (BucketInfo bucket : userBuckets) {
            List<ObjectInfo> recycled = objectInfoMapper.selectList(
                    new LambdaQueryWrapper<ObjectInfo>()
                            .eq(ObjectInfo::getBucketId, bucket.getId())
                            .eq(ObjectInfo::getStatus, ObjectInfo.Status.RECYCLED));

            for (int from = 0; from < recycled.size(); from += STORAGE_DELETE_CHUNK_SIZE) {
                List<ObjectInfo> chunk = recycled.subList(
                        from, Math.min(from + STORAGE_DELETE_CHUNK_SIZE, recycled.size()));
                Map<String, String> failures = deleteStorageObjects(
                        bucket.getBucketName(),
                        chunk.stream().map(ObjectInfo::getObjectKey).toList());

                for (ObjectInfo obj : chunk) {
                    if (failures.containsKey(obj.getObjectKey())) {
                        log.error("清空回收站: 删除文件失败，跳过该对象: bucket={}, key={}, reason={}",
                                bucket.getBucketName(), obj.getObjectKey(), failures.get(obj.getObjectKey()));
                        continue;
                    }
                    try {
                        objectInfoMapper.delete(
                                new LambdaQueryWrapper<ObjectInfo>()
                                        .eq(ObjectInfo::getId, obj.getId())
                                        .eq(ObjectInfo::getBucketId, obj.getBucketId()));
                        deleted++;
                    } catch (Exception e) {
                        log.warn("清空回收站跳过失败文件: bucket={}, key={}",
                                bucket.getBucketName(), obj.getObjectKey());
                    }
                }
            }
        }
        log.info("回收站已清空: userId={}, deleted={}个对象", userId, deleted);
    }

    private static String stripLeadingSlash(String key) {
        if (key != null && key.startsWith("/")) {
            return key.substring(1);
        }
        return key;
    }

    /**
     * 调 object-storage 删除单个对象。404 视为文件已不存在；其它错误继续上抛，
     * 由调用方决定保留索引行还是报错。内部令牌由 RestTemplate 拦截器统一注入，
     * 连接/读取超时由 RestTemplateConfig 统一配置。
     */
    private void deleteStorageObject(String bucketName, String objectKey) {
        String key = stripLeadingSlash(objectKey);
        try {
            restTemplate.delete("http://object-storage:38081/{bucket}/{objectKey}",
                    bucketName, key);
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound e) {
            log.warn("object-storage 返回 404，文件已不存在: bucket={}, key={}", bucketName, objectKey);
        }
    }

    /**
     * 批量调 object-storage 删除对象（POST /{bucket}?delete，按 {@link #STORAGE_DELETE_CHUNK_SIZE} 分片）。
     *
     * <p>逐 key 返回删除失败的原始 objectKey -> 原因（空 Map 表示全部成功）。整片请求失败
     * （超时 / 5xx / 连接失败）时该片全部视为失败，索引行保留到下一轮重试；返回 404 与单对象
     * 删除语义一致，按对象已不存在处理。内部令牌由 RestTemplate 拦截器统一注入。
     */
    private Map<String, String> deleteStorageObjects(String bucketName, List<String> objectKeys) {
        Map<String, String> failures = new LinkedHashMap<>();
        for (int from = 0; from < objectKeys.size(); from += STORAGE_DELETE_CHUNK_SIZE) {
            List<String> chunk = objectKeys.subList(
                    from, Math.min(from + STORAGE_DELETE_CHUNK_SIZE, objectKeys.size()));
            List<String> normalizedKeys = new ArrayList<>();
            List<Map<String, String>> objects = new ArrayList<>();
            for (String objectKey : chunk) {
                String key = stripLeadingSlash(objectKey);
                normalizedKeys.add(key);
                objects.add(Map.of("key", key));
            }

            try {
                // 显式 JSON：类路径上的 Jackson XML 转换器会先于 JSON 被选中，不设会写成/读成 XML
                HttpHeaders headers = new HttpHeaders();
                headers.setContentType(MediaType.APPLICATION_JSON);
                headers.setAccept(List.of(MediaType.APPLICATION_JSON));
                HttpEntity<Map<String, Object>> request =
                        new HttpEntity<>(Map.of("objects", objects), headers);
                InternalBatchDeleteResponse response = restTemplate.postForObject(
                        "http://object-storage:38081/{bucket}?delete",
                        request,
                        InternalBatchDeleteResponse.class,
                        bucketName);
                InternalBatchDeleteResponse.DeleteData data = response != null ? response.getData() : null;
                Map<String, String> errors = data != null && data.getErrors() != null
                        ? data.getErrors() : Map.of();
                Set<String> deleted = new HashSet<>(data != null && data.getDeleted() != null
                        ? data.getDeleted() : List.of());

                for (int i = 0; i < chunk.size(); i++) {
                    String objectKey = chunk.get(i);
                    String key = normalizedKeys.get(i);
                    if (errors.containsKey(key)) {
                        failures.put(objectKey, errors.get(key));
                    } else if (!deleted.contains(key)) {
                        failures.put(objectKey, "object-storage 未返回该 key 的删除结果");
                    }
                }
            } catch (org.springframework.web.client.HttpClientErrorException.NotFound e) {
                log.warn("object-storage 返回 404，文件已不存在: bucket={}, keys={}",
                        bucketName, normalizedKeys);
            } catch (Exception e) {
                log.error("批量调用 object-storage 删除文件失败: bucket={}, keys={}",
                        bucketName, normalizedKeys, e);
                for (String objectKey : chunk) {
                    failures.put(objectKey, "object-storage 调用失败: " + e.getMessage());
                }
            }
        }
        return failures;
    }
}
