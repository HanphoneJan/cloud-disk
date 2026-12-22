package com.clouddisk.storage.security;

import com.clouddisk.common.dto.Result;
import com.clouddisk.common.enums.S3ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.clouddisk.common.sigv4.S3RequestMarker;
import com.clouddisk.common.sigv4.SigV4Errors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Bucket 归属校验：路径首段就是 Bucket 名，和对象存储的寻址方式一致。
 *
 * <p>只在 HTTP 入口生效。outbox 重投、定时任务这类内部动作不经过这里，
 * 所以不需要「按 X-User-Id 是否为空判断是不是内部调用」。
 *
 * <p>这层只解决「登录用户能不能动别人的 Bucket」。网关会覆盖 X-User-Id，
 * 但 38081 端口仍直接映射在宿主机上，直连可以随便写这个头 —— 把后端端口
 * 收回内网之前，身份本身仍然是可以伪造的。
 *
 * <p>服务间调用（object-metadata 清理回收站时删除对象）使用
 * {@code X-Internal-Token} 识别，不走用户身份。令牌来自环境变量
 * {@code INTERNAL_API_TOKEN}，两个服务必须一致。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class BucketOwnerFilter extends OncePerRequestFilter {

    private static final String USER_ID_HEADER = "X-User-Id";
    public static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

    private final BucketOwnerResolver ownerResolver;
    private final ObjectMapper objectMapper;
    private final String internalToken;

    public BucketOwnerFilter(BucketOwnerResolver ownerResolver, ObjectMapper objectMapper,
            @Value("${clouddisk.internal-token:}") String internalToken) {
        this.ownerResolver = ownerResolver;
        this.objectMapper = objectMapper;
        this.internalToken = internalToken;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String uri = request.getRequestURI();
        if (uri != null && (uri.equals("/actuator") || uri.startsWith("/actuator/"))) {
            filterChain.doFilter(request, response);
            return;
        }
        String internalHeader = request.getHeader(INTERNAL_TOKEN_HEADER);
        if (internalToken != null && !internalToken.isBlank()
                && internalHeader != null && internalToken.equals(internalHeader)) {
            filterChain.doFilter(request, response);
            return;
        }
        String bucket = firstPathSegment(uri);
        if (bucket == null) {
            filterChain.doFilter(request, response);
            return;
        }

        Long userId = parseUserId(request.getHeader(USER_ID_HEADER));
        if (userId == null) {
            log.debug("缺少用户身份，拒绝访问: {} {}", request.getMethod(), request.getRequestURI());
            writeError(request, response, S3ErrorCode.ACCESS_DENIED, "Missing user identity");
            return;
        }

        Long owner = ownerResolver.ownerOf(bucket);
        if (owner == null) {
            writeError(request, response, S3ErrorCode.NO_SUCH_BUCKET,
                    "The specified bucket does not exist.");
            return;
        }
        if (!owner.equals(userId)) {
            log.warn("越权访问 Bucket: userId={}, bucket={}, owner={}, {} {}",
                    userId, bucket, owner, request.getMethod(), request.getRequestURI());
            writeError(request, response, S3ErrorCode.ACCESS_DENIED, "Access Denied.");
            return;
        }

        filterChain.doFilter(request, response);
    }

    /** @return 首段路径；根路径或空段返回 null（本服务没有根级接口） */
    static String firstPathSegment(String uri) {
        if (uri == null) {
            return null;
        }
        int start = 0;
        while (start < uri.length() && uri.charAt(start) == '/') {
            start++;
        }
        if (start >= uri.length()) {
            return null;
        }
        int end = uri.indexOf('/', start);
        String segment = end < 0 ? uri.substring(start) : uri.substring(start, end);
        return segment.isEmpty() ? null : segment;
    }

    private static Long parseUserId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void writeError(HttpServletRequest request, HttpServletResponse response,
            S3ErrorCode error, String message) throws IOException {
        if (S3RequestMarker.isS3(request)) {
            SigV4Errors.write(response, error, message);
            return;
        }
        response.setStatus(error.getHttpStatus().value());
        response.setContentType("application/json;charset=UTF-8");
        objectMapper.writeValue(response.getWriter(),
                Result.error(error.getHttpStatus().value(), message, error.getCode()));
    }
}
