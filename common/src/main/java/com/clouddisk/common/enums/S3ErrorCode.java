package com.clouddisk.common.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * S3 标准错误码枚举
 */
@Getter
@AllArgsConstructor
public enum S3ErrorCode {

    NO_SUCH_BUCKET(HttpStatus.NOT_FOUND, "NoSuchBucket", "The specified bucket does not exist."),
    NO_SUCH_KEY(HttpStatus.NOT_FOUND, "NoSuchKey", "The specified key does not exist."),
    NO_SUCH_UPLOAD(HttpStatus.NOT_FOUND, "NoSuchUpload", "The specified multipart upload does not exist."),

    BUCKET_ALREADY_EXISTS(HttpStatus.CONFLICT, "BucketAlreadyExists",
            "The requested bucket name is not available."),
    BUCKET_NOT_EMPTY(HttpStatus.CONFLICT, "BucketNotEmpty",
            "The bucket you tried to delete is not empty."),

    INVALID_PART(HttpStatus.BAD_REQUEST, "InvalidPart",
            "One or more of the specified parts could not be found."),
    INVALID_PART_ORDER(HttpStatus.BAD_REQUEST, "InvalidPartOrder",
            "The list of parts was not in ascending order."),
    ENTITY_TOO_LARGE(HttpStatus.BAD_REQUEST, "EntityTooLarge",
            "Your proposed upload exceeds the maximum allowed size."),
    INVALID_ARGUMENT(HttpStatus.BAD_REQUEST, "InvalidArgument", "Invalid argument."),
    INVALID_BUCKET_NAME(HttpStatus.BAD_REQUEST, "InvalidBucketName",
            "The specified bucket is not valid."),

    ACCESS_DENIED(HttpStatus.FORBIDDEN, "AccessDenied", "Access Denied."),
    INVALID_ACCESS_KEY_ID(HttpStatus.FORBIDDEN, "InvalidAccessKeyId",
            "The AWS Access Key Id you provided does not exist in our records."),
    SIGNATURE_DOES_NOT_MATCH(HttpStatus.FORBIDDEN, "SignatureDoesNotMatch",
            "The request signature we calculated does not match."),
    REQUEST_TIME_TOO_SKEWED(HttpStatus.FORBIDDEN, "RequestTimeTooSkewed",
            "The difference between the request time and the current time is too large."),

    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "ServiceUnavailable",
            "The service is temporarily unavailable, please retry later."),

    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "InternalError",
            "We encountered an internal error, please try again.");

    private final HttpStatus httpStatus;
    private final String code;
    private final String description;
}
