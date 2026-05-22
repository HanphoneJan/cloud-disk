package com.clouddisk.common.exception;

import com.clouddisk.common.enums.S3ErrorCode;

public class InvalidPartException extends BaseException {
    public InvalidPartException(String message) {
        super(S3ErrorCode.INVALID_PART, message);
    }
}
