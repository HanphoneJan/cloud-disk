package com.clouddisk.common.exception;

import com.clouddisk.common.dto.Result;
import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.sigv4.S3RequestMarker;
import com.clouddisk.common.sigv4.SigV4Errors;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import java.util.stream.Collectors;

/**
 * 全局异常处理器。
 *
 * <p>同一条 URL 服务两类客户端：JWT 前端要 JSON，SigV4 机器客户端要 S3 的
 * {@code <Error>} XML。按 {@link S3RequestMarker} 分流，前端契约不受影响。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> handleMethodArgumentNotValidException(
            MethodArgumentNotValidException ex, HttpServletRequest request) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .collect(Collectors.joining(", "));
        return error(request, S3ErrorCode.INVALID_ARGUMENT, message);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<?> handleMissingServletRequestParameterException(
            MissingServletRequestParameterException ex, HttpServletRequest request) {
        return error(request, S3ErrorCode.INVALID_ARGUMENT, ex.getMessage());
    }

    @ExceptionHandler(BaseException.class)
    public ResponseEntity<?> handleBaseException(
            BaseException ex, HttpServletRequest request) {
        S3ErrorCode error = ex.getErrorCode();
        log.warn("业务异常: code={}, message={}, path={}",
                error.getCode(), ex.getMessage(), request.getRequestURI());
        return error(request, error, ex.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<?> handleIllegalArgumentException(
            IllegalArgumentException ex, HttpServletRequest request) {
        return error(request, S3ErrorCode.INVALID_ARGUMENT, ex.getMessage());
    }

    @ExceptionHandler(UnsupportedOperationException.class)
    public ResponseEntity<?> handleUnsupportedOperationException(
            UnsupportedOperationException ex, HttpServletRequest request) {
        log.warn("不支持的操作: {}", ex.getMessage());
        if (S3RequestMarker.isS3(request)) {
            return ResponseEntity.status(501)
                    .contentType(MediaType.APPLICATION_XML)
                    .body(SigV4Errors.xml(S3ErrorCode.INVALID_ARGUMENT, ex.getMessage()));
        }
        return ResponseEntity.status(501).body(Result.error(501, ex.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> handleException(Exception ex, HttpServletRequest request) {
        log.error("未预期异常: type={}, message={}", ex.getClass().getSimpleName(), ex.getMessage());
        return error(request, S3ErrorCode.INTERNAL_ERROR, S3ErrorCode.INTERNAL_ERROR.getDescription());
    }

    private ResponseEntity<?> error(HttpServletRequest request, S3ErrorCode error, String message) {
        if (S3RequestMarker.isS3(request)) {
            return ResponseEntity.status(error.getHttpStatus())
                    .contentType(MediaType.APPLICATION_XML)
                    .body(SigV4Errors.xml(error, message));
        }
        return ResponseEntity.status(error.getHttpStatus())
                .body(Result.error(error.getHttpStatus().value(), message, error.getCode()));
    }
}
