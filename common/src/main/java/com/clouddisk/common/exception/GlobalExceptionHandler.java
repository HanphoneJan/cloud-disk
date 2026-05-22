package com.clouddisk.common.exception;

import com.clouddisk.common.dto.Result;
import com.clouddisk.common.enums.S3ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import java.util.stream.Collectors;

/**
 * 全局异常处理器
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<String>> handleMethodArgumentNotValidException(
            MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .collect(Collectors.joining(", "));
        S3ErrorCode error = S3ErrorCode.INVALID_ARGUMENT;
        return ResponseEntity.status(error.getHttpStatus())
                .body(Result.error(error.getHttpStatus().value(),
                        message, error.getCode()));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Result<String>> handleMissingServletRequestParameterException(
            MissingServletRequestParameterException ex) {
        S3ErrorCode error = S3ErrorCode.INVALID_ARGUMENT;
        return ResponseEntity.status(error.getHttpStatus())
                .body(Result.error(error.getHttpStatus().value(),
                        ex.getMessage(), error.getCode()));
    }

    @ExceptionHandler(BaseException.class)
    public ResponseEntity<Result<String>> handleBaseException(
            BaseException ex, HttpServletRequest request) {
        S3ErrorCode error = ex.getErrorCode();
        log.warn("业务异常: code={}, message={}, path={}",
                error.getCode(), ex.getMessage(), request.getRequestURI());
        return ResponseEntity.status(error.getHttpStatus())
                .body(Result.error(error.getHttpStatus().value(),
                        ex.getMessage(), error.getCode()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Result<String>> handleIllegalArgumentException(
            IllegalArgumentException ex) {
        S3ErrorCode error = S3ErrorCode.INVALID_ARGUMENT;
        return ResponseEntity.status(error.getHttpStatus())
                .body(Result.error(error.getHttpStatus().value(),
                        ex.getMessage(), error.getCode()));
    }

    @ExceptionHandler(UnsupportedOperationException.class)
    public ResponseEntity<Result<String>> handleUnsupportedOperationException(
            UnsupportedOperationException ex) {
        log.warn("不支持的操作: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED)
                .body(Result.error(501, ex.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<String>> handleException(Exception ex) {
        log.error("未预期异常: type={}, message={}", ex.getClass().getSimpleName(), ex.getMessage());
        S3ErrorCode error = S3ErrorCode.INTERNAL_ERROR;
        return ResponseEntity.status(error.getHttpStatus())
                .body(Result.error(error.getHttpStatus().value(),
                        error.getDescription(), error.getCode()));
    }
}
