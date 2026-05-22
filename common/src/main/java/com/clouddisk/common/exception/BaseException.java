package com.clouddisk.common.exception;

import com.clouddisk.common.enums.S3ErrorCode;
import lombok.Getter;

/**
 * 业务异常基类
 */
@Getter
public class BaseException extends RuntimeException {

    private final S3ErrorCode errorCode;

    public BaseException(S3ErrorCode errorCode) {
        super(errorCode.getDescription());
        this.errorCode = errorCode;
    }

    public BaseException(S3ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
}
