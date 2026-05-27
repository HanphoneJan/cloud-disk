package com.clouddisk.metadata.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.clouddisk.metadata.entity.BucketInfo;

public interface BucketService {

    BucketInfo createBucket(String bucketName, String region, String storageType, Long userId);

    Page<BucketInfo> listBuckets(Long userId, int pageNum, int pageSize);

    void deleteBucket(String bucketName);

    BucketInfo headBucket(String bucketName);
}
