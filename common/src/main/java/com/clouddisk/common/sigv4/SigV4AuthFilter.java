package com.clouddisk.common.sigv4;

import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.exception.BaseException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * SigV4 认证入口。只在请求确实带 SigV4 签名时介入，其余请求原样放行给 JWT 路径。
 *
 * <p>验签通过后：打上 {@link S3RequestMarker} 标记，并用 {@link UserIdRequestWrapper}
 * 覆盖 {@code X-User-Id}。之后的归属校验、业务控制器都按同一个身份工作。
 *
 * <p>进程内缓存 AK → SK 五分钟：S3 请求量比控制面大得多，每个请求查一次库不值当；
 * 代价是吊销密钥后最多五分钟旧 AK 仍然可用。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class SigV4AuthFilter extends OncePerRequestFilter {

    private static final long CACHE_TTL_MILLIS = 5 * 60 * 1000L;

    private final SigV4Verifier verifier;
    private final ObjectProvider<SigV4CredentialProvider> credentialProvider;
    private final Map<String, CachedCredential> cache = new ConcurrentHashMap<>();

    @Autowired
    public SigV4AuthFilter(ObjectProvider<SigV4CredentialProvider> credentialProvider) {
        this(credentialProvider, java.time.Clock.systemUTC());
    }

    /** 测试用：把「现在」钉住，才能回放固定签名向量。 */
    public SigV4AuthFilter(ObjectProvider<SigV4CredentialProvider> credentialProvider,
            java.time.Clock clock) {
        this.credentialProvider = credentialProvider;
        this.verifier = new SigV4Verifier(clock);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        SigV4Auth auth = SigV4Auth.parse(request);
        if (auth == null) {
            filterChain.doFilter(request, response);
            return;
        }

        SigV4Credentials credentials;
        try {
            credentials = lookup(auth.accessKey());
            if (credentials == null) {
                throw new BaseException(S3ErrorCode.INVALID_ACCESS_KEY_ID,
                        "The AWS Access Key Id you provided does not exist in our records.");
            }
            verifier.verify(request, credentials);
        } catch (BaseException e) {
            log.warn("SigV4 验签失败: {} {} -> {}",
                    request.getMethod(), request.getRequestURI(), e.getErrorCode().getCode());
            SigV4Errors.write(response, e.getErrorCode(), e.getMessage());
            return;
        }

        request.setAttribute(S3RequestMarker.ATTRIBUTE, Boolean.TRUE);
        filterChain.doFilter(new UserIdRequestWrapper(request, credentials.userId()), response);
    }

    private SigV4Credentials lookup(String accessKey) {
        CachedCredential cached = cache.get(accessKey);
        long now = System.currentTimeMillis();
        if (cached != null && cached.expiresAt > now) {
            return cached.credentials;
        }
        SigV4CredentialProvider provider = credentialProvider.getIfAvailable();
        if (provider == null) {
            log.warn("没有 SigV4CredentialProvider，无法验签 accessKey={}", accessKey);
            return null;
        }
        SigV4Credentials credentials = provider.find(accessKey).orElse(null);
        if (credentials != null) {
            cache.put(accessKey, new CachedCredential(credentials, now + CACHE_TTL_MILLIS));
        }
        return credentials;
    }

    /** 密钥被吊销后让缓存立刻失效（管理接口调用）。 */
    public void evict(String accessKey) {
        cache.remove(accessKey);
    }

    /** 只用于测试与诊断。 */
    public List<String> cachedAccessKeys() {
        return List.copyOf(cache.keySet());
    }

    private record CachedCredential(SigV4Credentials credentials, long expiresAt) {
    }
}
