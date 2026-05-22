package com.clouddisk.common.exception;

import com.clouddisk.common.enums.S3ErrorCode;

public class ObjectNotFoundException extends BaseException {
    public ObjectNotFoundException() {
        super(S3ErrorCode.NO_SUCH_KEY);
    }
    public ObjectNotFoundException(String key) {
        super(S3ErrorCode.NO_SUCH_KEY, "The specified key does not exist: " + key);
    }
}
