package com.clouddisk.common.exception;

import com.clouddisk.common.enums.S3ErrorCode;

public class InvalidPartOrderException extends BaseException {
    public InvalidPartOrderException() {
        super(S3ErrorCode.INVALID_PART_ORDER);
    }
}
