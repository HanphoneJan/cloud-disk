package com.clouddisk.metadata.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.clouddisk.common.constant.BusinessConstants;
import com.clouddisk.common.constant.RedisKeyConstants;
import com.clouddisk.common.exception.BucketAlreadyExistsException;
import com.clouddisk.common.exception.BucketNotEmptyException;
import com.clouddisk.common.exception.BucketNotFoundException;
import com.clouddisk.metadata.entity.BucketInfo;
import com.clouddisk.metadata.mapper.BucketInfoMapper;
import com.clouddisk.metadata.mapper.ObjectInfoMapper;
import com.clouddisk.metadata.service.BucketService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class BucketServiceImpl implements BucketService {

    private final BucketInfoMapper bucketInfoMapper;
    private final ObjectInfoMapper objectInfoMapper;
    private final RedissonClient redissonClient;

    @Override
    public BucketInfo createBucket(String bucketName, String region, String storageType, Long userId) {
        // 按名字查，不带状态条件：被删过的桶还占着 bucket_name 的唯一索引。
        // 只查 ACTIVE 会在复活同名桶时撞唯一键，直接 500。
        BucketInfo existing = bucketInfoMapper.selectOne(
                new LambdaQueryWrapper<BucketInfo>()
                        .eq(BucketInfo::getBucketName, bucketName));
        if (existing != null) {
            if (existing.getStatus() == BucketInfo.Status.ACTIVE) {
                throw new BucketAlreadyExistsException(bucketName);
            }
            // DELETED 的桶：复用这一行复活。删桶时要求桶为空，所以用量从 0 起算。
            existing.setStatus(BucketInfo.Status.ACTIVE);
            existing.setOwnerUserId(userId != null ? userId : 1L);
            existing.setRegion(region != null ? region : BusinessConstants.DEFAULT_REGION);
            existing.setStorageType(storageType != null ? storageType : "MINIO");
            existing.setUsedBytes(0L);
            bucketInfoMapper.updateById(existing);
            redissonClient.getBucket(RedisKeyConstants.KEY_BUCKETS_LIST + existing.getOwnerUserId())
                    .delete();
            log.info("Bucket 已复活: name={}, id={}", bucketName, existing.getId());
            return existing;
        }

        BucketInfo bucket = new BucketInfo();
        bucket.setBucketName(bucketName);
        bucket.setRegion(region != null ? region : BusinessConstants.DEFAULT_REGION);
        bucket.setStorageType(storageType != null ? storageType : "MINIO");
        bucket.setOwnerUserId(userId != null ? userId : 1L);

        bucketInfoMapper.insert(bucket);

        // 清除 Bucket 列表缓存
        redissonClient.getBucket(RedisKeyConstants.KEY_BUCKETS_LIST + userId).delete();

        log.info("Bucket 已创建: name={}, region={}, storageType={}", bucketName, region, bucket.getStorageType());
        return bucket;
    }

    @Override
    public com.baomidou.mybatisplus.extension.plugins.pagination.Page<BucketInfo> listBuckets(Long userId, int pageNum, int pageSize) {
        LambdaQueryWrapper<BucketInfo> wrapper = new LambdaQueryWrapper<BucketInfo>()
                .eq(BucketInfo::getStatus, BucketInfo.Status.ACTIVE);
        if (userId != null) {
            wrapper.eq(BucketInfo::getOwnerUserId, userId);
        }
        wrapper.orderByDesc(BucketInfo::getCreatedAt);
        return bucketInfoMapper.selectPage(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(pageNum, pageSize), wrapper);
    }

    @Override
    public void deleteBucket(String bucketName) {
        BucketInfo bucket = headBucket(bucketName);

        // 检查 Bucket 是否为空
        long objectCount = objectInfoMapper.countByBucketId(bucket.getId());
        if (objectCount > 0) {
            throw new BucketNotEmptyException(bucketName);
        }

        bucket.setStatus(BucketInfo.Status.DELETED);
        bucketInfoMapper.updateById(bucket);

        log.info("Bucket 已删除: name={}", bucketName);
    }

    @Override
    public BucketInfo headBucket(String bucketName) {
        BucketInfo bucket = bucketInfoMapper.selectOne(
                new LambdaQueryWrapper<BucketInfo>()
                        .eq(BucketInfo::getBucketName, bucketName)
                        .eq(BucketInfo::getStatus, BucketInfo.Status.ACTIVE));
        if (bucket == null) {
            throw new BucketNotFoundException(bucketName);
        }
        return bucket;
    }
}
