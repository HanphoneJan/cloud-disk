package com.clouddisk.metadata.security;

import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.exception.BaseException;
import com.clouddisk.metadata.entity.BucketInfo;
import com.clouddisk.metadata.service.BucketService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Bucket 归属校验（控制面）。
 *
 * <p>和 object-storage 的 {@code BucketOwnerFilter} 是同一套口径：
 * 只按 {@code bucket_info.owner_user_id} 判断，没有角色与策略。
 */
@Component
@RequiredArgsConstructor
public class BucketOwnershipGuard {

    private final BucketService bucketService;

    /**
     * @return Bucket 元数据，省掉调用方再查一次
     * @throws BaseException 无权访问时抛 {@link S3ErrorCode#ACCESS_DENIED}
     */
    public BucketInfo requireOwner(String bucketName, Long userId) {
        BucketInfo bucket = bucketService.headBucket(bucketName);
        if (userId == null || !userId.equals(bucket.getOwnerUserId())) {
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "Access Denied.");
        }
        return bucket;
    }
}
