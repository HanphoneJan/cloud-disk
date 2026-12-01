package com.clouddisk.gateway.filter;

import com.clouddisk.common.constant.RedisKeyConstants;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import io.jsonwebtoken.security.WeakKeyException;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonReactiveClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/**
 * JWT Token 验证全局过滤器
 * 排除路径：登录、注册、健康检查
 */
@Slf4j
@Component
public class AuthFilter implements GlobalFilter, Ordered {

    private static final Set<String> EXCLUDE_PATHS_EXACT = Set.of(
            "/login", "/register", "/logout", "/health");

    private static final List<String> EXCLUDE_PATHS_PREFIX = List.of(
            "/actuator", "/share");

    private final SecretKey signingKey;
    private final RedissonReactiveClient redissonClient;

    public AuthFilter(@Value("${jwt.secret}") String secret,
                      RedissonReactiveClient redissonClient) {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new WeakKeyException("JWT secret key must be at least 256 bits (32 bytes) for HS256");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.redissonClient = redissonClient;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        String method = exchange.getRequest().getMethod().name();
        log.info("[GATEWAY-REQ] {} {}", method, path);

        // 机器客户端走 SigV4：不认 Bearer，也不在这里注入身份。
        // 验签与 X-User-Id 由 object-storage / object-metadata 的
        // SigV4AuthFilter 完成（两边共用 common 里的实现）。
        if (isSigV4Request(exchange)) {
            return chain.filter(exchange);
        }

        if (EXCLUDE_PATHS_EXACT.contains(path)) {
            return chain.filter(exchange);
        }

        for (String prefix : EXCLUDE_PATHS_PREFIX) {
            if (path.startsWith(prefix)) {
                return chain.filter(exchange);
            }
        }

        String authHeader = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return unauthorized(exchange, "Missing or invalid Authorization header");
        }

        String token = authHeader.substring(7);
        Claims claims;
        try {
            claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (ExpiredJwtException e) {
            return unauthorized(exchange, "Token expired");
        } catch (SignatureException | MalformedJwtException e) {
            return unauthorized(exchange, "Invalid token");
        } catch (Exception e) {
            return unauthorized(exchange, "Authentication failed");
        }

        String userId = claims.getSubject();

        return redissonClient.getBucket(RedisKeyConstants.KEY_JWT_BLACKLIST + token)
                .isExists()
                .flatMap(exists -> {
                    if (exists) {
                        log.warn("JWT 黑名单命中: path={}", path);
                        return unauthorized(exchange, "Token has been revoked");
                    }
                    ServerWebExchange mutatedExchange = exchange.mutate()
                            .request(r -> r.header("X-User-Id", userId))
                            .build();
                    log.debug("JWT 验证通过: userId={}, path={}", userId, path);
                    return chain.filter(mutatedExchange);
                });
    }

    @Override
    public int getOrder() {
        return -100;
    }

    /**
     * 只认两种「这是 SigV4」的信号：Authorization 头，或完整的 presign query。
     * 刻意不看单独的 X-Amz-Signature —— 只带那个参数应当走 JWT 分支吃 401，
     * 不能凭它跳过鉴权。
     */
    private boolean isSigV4Request(ServerWebExchange exchange) {
        String authorization = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authorization != null && authorization.startsWith("AWS4-HMAC-SHA256 ")) {
            return true;
        }
        String algorithm = exchange.getRequest().getQueryParams().getFirst("X-Amz-Algorithm");
        return "AWS4-HMAC-SHA256".equals(algorithm);
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = String.format("{\"code\":401,\"message\":\"%s\"}", message);
        DataBuffer buffer = response.bufferFactory()
                .wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }
}
