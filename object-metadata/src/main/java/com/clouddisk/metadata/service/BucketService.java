package com.clouddisk.metadata.service;

import com.clouddisk.metadata.entity.BucketInfo;

import java.util.List;

public interface BucketService {

    BucketInfo createBucket(String bucketName, String region, String storageType, Long userId);

    List<BucketInfo> listBuckets(Long userId);

    void deleteBucket(String bucketName);

    BucketInfo headBucket(String bucketName);
}
