package com.clouddisk.common.exception;

import com.clouddisk.common.enums.S3ErrorCode;

public class BucketNotEmptyException extends BaseException {
    public BucketNotEmptyException(String bucketName) {
        super(S3ErrorCode.BUCKET_NOT_EMPTY, "The bucket you tried to delete is not empty: " + bucketName);
    }
}
