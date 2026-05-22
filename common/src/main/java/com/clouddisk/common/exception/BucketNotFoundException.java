package com.clouddisk.common.exception;

import com.clouddisk.common.enums.S3ErrorCode;

public class BucketNotFoundException extends BaseException {
    public BucketNotFoundException() {
        super(S3ErrorCode.NO_SUCH_BUCKET);
    }
    public BucketNotFoundException(String bucketName) {
        super(S3ErrorCode.NO_SUCH_BUCKET, "The specified bucket does not exist: " + bucketName);
    }
}
