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

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class BucketServiceImpl implements BucketService {

    private final BucketInfoMapper bucketInfoMapper;
    private final ObjectInfoMapper objectInfoMapper;
    private final RedissonClient redissonClient;

    @Override
    public BucketInfo createBucket(String bucketName, String region, String storageType, Long userId) {
        // 检查 Bucket 是否已存在
        BucketInfo existing = bucketInfoMapper.selectOne(
                new LambdaQueryWrapper<BucketInfo>()
                        .eq(BucketInfo::getBucketName, bucketName)
                        .eq(BucketInfo::getStatus, BucketInfo.Status.ACTIVE));
        if (existing != null) {
            throw new BucketAlreadyExistsException(bucketName);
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
