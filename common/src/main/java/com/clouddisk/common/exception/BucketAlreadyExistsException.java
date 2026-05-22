package com.clouddisk.common.exception;

import com.clouddisk.common.enums.S3ErrorCode;

public class BucketAlreadyExistsException extends BaseException {
    public BucketAlreadyExistsException(String bucketName) {
        super(S3ErrorCode.BUCKET_ALREADY_EXISTS, "The requested bucket name is not available: " + bucketName);
    }
}
