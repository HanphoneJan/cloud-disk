package com.clouddisk.gateway.filter;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RBucketReactive;
import org.redisson.api.RedissonReactiveClient;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 网关的两次分流：JWT 与 SigV4。
 *
 * <p>重点不是「SigV4 能过」，而是「只带 X-Amz-Signature 不能过」—— 那是一条
 * 可以绕过鉴权的口子，必须被钉住。
 */
@DisplayName("AuthFilter — JWT 与 SigV4 分流")
class AuthFilterTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";
    private static final SecretKey KEY =
            Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    private AuthFilter filter;
    private RBucketReactive<Object> blacklistBucket;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        RedissonReactiveClient redisson = mock(RedissonReactiveClient.class);
        blacklistBucket = mock(RBucketReactive.class);
        when(redisson.getBucket(anyString())).thenReturn(blacklistBucket);
        when(blacklistBucket.isExists()).thenReturn(Mono.just(false));
        filter = new AuthFilter(SECRET, redisson);
    }

    private MockServerWebExchange exchange(MockServerHttpRequest.BaseBuilder<?> builder) {
        return MockServerWebExchange.from(builder.build());
    }

    private boolean run(ServerWebExchange exchange) {
        AtomicReference<Boolean> passed = new AtomicReference<>(false);
        filter.filter(exchange, e -> {
            passed.set(true);
            return Mono.empty();
        }).block();
        return passed.get();
    }

    @Test
    @DisplayName("SigV4 Authorization 头：跳过 JWT，直接进路由")
    void shouldPassThroughSigV4Header() {
        MockServerWebExchange exchange = exchange(MockServerHttpRequest.get("/mybucket/a.txt")
                .header("Authorization",
                        "AWS4-HMAC-SHA256 Credential=AK/20261201/us-east-1/s3/aws4_request, "
                                + "SignedHeaders=host, Signature=deadbeef"));

        assertTrue(run(exchange));
        assertNull(exchange.getResponse().getStatusCode(), "放行时不应写响应");
        verifyNoInteractions(blacklistBucket);
    }

    @Test
    @DisplayName("完整 presign query：跳过 JWT")
    void shouldPassThroughPresignedQuery() {
        MockServerWebExchange exchange = exchange(MockServerHttpRequest.get(
                "/mybucket/a.txt?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Signature=deadbeef"));

        assertTrue(run(exchange));
    }

    @Test
    @DisplayName("只带 X-Amz-Signature 不跳过 JWT：401")
    void shouldNotBypassOnSignatureAlone() {
        MockServerWebExchange exchange = exchange(MockServerHttpRequest.get(
                "/mybucket/a.txt?X-Amz-Signature=deadbeef"));

        assertFalse(run(exchange));
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    @DisplayName("没有 Authorization：401")
    void shouldRejectMissingToken() {
        MockServerWebExchange exchange = exchange(MockServerHttpRequest.get("/mybucket/a.txt"));

        assertFalse(run(exchange));
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    @DisplayName("合法 JWT：放行并注入 X-User-Id")
    void shouldInjectUserIdForValidJwt() {
        String token = Jwts.builder().subject("42").signWith(KEY).compact();
        MockServerWebExchange exchange = exchange(MockServerHttpRequest.get("/mybucket/a.txt")
                .header("Authorization", "Bearer " + token));

        AtomicReference<String> userId = new AtomicReference<>();
        filter.filter(exchange, e -> {
            userId.set(e.getRequest().getHeaders().getFirst("X-User-Id"));
            return Mono.empty();
        }).block();

        assertEquals("42", userId.get());
    }

    @Test
    @DisplayName("被拉黑的 JWT：401")
    void shouldRejectBlacklistedToken() {
        when(blacklistBucket.isExists()).thenReturn(Mono.just(true));
        String token = Jwts.builder().subject("42").signWith(KEY).compact();
        MockServerWebExchange exchange = exchange(MockServerHttpRequest.get("/mybucket/a.txt")
                .header("Authorization", "Bearer " + token));

        assertFalse(run(exchange));
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    @DisplayName("签名错误的 JWT：401")
    void shouldRejectBadSignature() {
        String token = Jwts.builder().subject("42")
                .signWith(Keys.hmacShaKeyFor(
                        "ffffffffffffffffffffffffffffffff".getBytes(StandardCharsets.UTF_8)))
                .compact();
        MockServerWebExchange exchange = exchange(MockServerHttpRequest.get("/mybucket/a.txt")
                .header("Authorization", "Bearer " + token));

        assertFalse(run(exchange));
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    @DisplayName("放行清单内的路径不查 token")
    void shouldSkipLogin() {
        MockServerWebExchange exchange = exchange(MockServerHttpRequest.post("/login"));
        assertTrue(run(exchange));
    }
}
