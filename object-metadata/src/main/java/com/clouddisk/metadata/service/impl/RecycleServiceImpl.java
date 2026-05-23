package com.clouddisk.metadata.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.clouddisk.common.constant.BusinessConstants;
import com.clouddisk.common.exception.BaseException;
import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.metadata.entity.BucketInfo;
import com.clouddisk.metadata.entity.ObjectInfo;
import com.clouddisk.metadata.mapper.BucketInfoMapper;
import com.clouddisk.metadata.mapper.ObjectInfoMapper;
import com.clouddisk.metadata.service.RecycleService;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class RecycleServiceImpl implements RecycleService {

    private final ObjectInfoMapper objectInfoMapper;
    private final BucketInfoMapper bucketInfoMapper;
    private final RestTemplate restTemplate;

    @Override
    public List<ObjectInfo> listRecycled(Long bucketId, Long userId) {
        LambdaQueryWrapper<ObjectInfo> wrapper = new LambdaQueryWrapper<ObjectInfo>()
                .eq(ObjectInfo::getStatus, ObjectInfo.Status.RECYCLED);
        if (bucketId != null) {
            wrapper.eq(ObjectInfo::getBucketId, bucketId);
        }
        return objectInfoMapper.selectList(wrapper);
    }

    @Override
    public void restoreObject(Long objectId, Long bucketId) {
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
     * 将超过 30 天的 RECYCLED 对象标记为 DELETED，并物理删除 MinIO 文件
     */
    @Override
    @XxlJob("recycleCleanupHandler")
    public void cleanExpiredObjects() {
        LocalDateTime threshold = LocalDateTime.now().minusDays(BusinessConstants.RECYCLE_RETENTION_DAYS);
        LambdaQueryWrapper<ObjectInfo> wrapper = new LambdaQueryWrapper<ObjectInfo>()
                .eq(ObjectInfo::getStatus, ObjectInfo.Status.RECYCLED)
                .lt(ObjectInfo::getUpdatedAt, threshold);

        List<ObjectInfo> expired = objectInfoMapper.selectList(wrapper);
        if (expired.isEmpty()) {
            return;
        }

        log.info("回收站过期清理: 发现 {} 个过期对象", expired.size());
        for (ObjectInfo obj : expired) {
            objectInfoMapper.update(null,
                    new LambdaUpdateWrapper<ObjectInfo>()
                            .eq(ObjectInfo::getId, obj.getId())
                            .set(ObjectInfo::getStatus, ObjectInfo.Status.DELETED));

            // 物理删除 MinIO 文件
            try {
                BucketInfo bucket = bucketInfoMapper.selectById(obj.getBucketId());
                if (bucket != null) {
                    String key = stripLeadingSlash(obj.getObjectKey());
                    restTemplate.delete("http://object-storage:38081/{bucket}/{objectKey}",
                            bucket.getBucketName(), key);
                }
            } catch (org.springframework.web.client.HttpClientErrorException e) {
                log.warn("回收站清理: object-storage 返回 4xx (文件可能已不存在): bucket={}, key={}, status={}",
                        obj.getBucketId(), obj.getObjectKey(), e.getStatusCode().value());
            } catch (Exception e) {
                log.error("回收站清理: 物理删除文件失败, 稍后重试: bucket={}, key={}",
                        obj.getBucketId(), obj.getObjectKey(), e);
                continue;
            }

            objectInfoMapper.delete(
                    new LambdaQueryWrapper<ObjectInfo>()
                            .eq(ObjectInfo::getId, obj.getId())
                            .eq(ObjectInfo::getBucketId, obj.getBucketId()));
            log.info("回收站对象已过期清理: id={}, key={}", obj.getId(), obj.getObjectKey());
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

        // 调用 object-storage 删除 MinIO 文件（文件可能已在软删除时被移除，忽略 4xx 错误）
        try {
            String key = stripLeadingSlash(obj.getObjectKey());
            restTemplate.delete("http://object-storage:38081/{bucket}/{objectKey}",
                    bucket.getBucketName(), key);
        } catch (org.springframework.web.client.HttpClientErrorException e) {
            log.warn("永久删除: object-storage 返回 4xx (文件可能已不存在): bucket={}, key={}, status={}",
                    bucket.getBucketName(), obj.getObjectKey(), e.getStatusCode().value());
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

            for (ObjectInfo obj : recycled) {
                try {
                    String key = stripLeadingSlash(obj.getObjectKey());
                    restTemplate.delete("http://object-storage:38081/{bucket}/{objectKey}",
                            bucket.getBucketName(), key);
                } catch (org.springframework.web.client.HttpClientErrorException e) {
                    log.warn("清空回收站: object-storage 返回 4xx (文件可能已不存在): bucket={}, key={}, status={}",
                            bucket.getBucketName(), obj.getObjectKey(), e.getStatusCode().value());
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
        log.info("回收站已清空: userId={}, deleted={}个对象", userId, deleted);
    }

    private static String stripLeadingSlash(String key) {
        if (key != null && key.startsWith("/")) {
            return key.substring(1);
        }
        return key;
    }
}
