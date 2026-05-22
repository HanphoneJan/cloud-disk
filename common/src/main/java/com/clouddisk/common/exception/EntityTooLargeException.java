package com.clouddisk.common.exception;

import com.clouddisk.common.enums.S3ErrorCode;

public class EntityTooLargeException extends BaseException {
    public EntityTooLargeException() {
        super(S3ErrorCode.ENTITY_TOO_LARGE);
    }
}
