package com.clouddisk.common.sigv4;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验签通过之后必须把身份写到 {@code X-User-Id} 上，否则后面的归属校验
 * 拿不到人；失败时必须回 S3 的 XML，而不是 JSON。
 *
 * <p>签名向量来自 botocore，与 {@link SigV4VerifierTest} 是同一组。
 */
@DisplayName("SigV4AuthFilter — 认证入口")
class SigV4AuthFilterTest {

    private static final String AK = "AKIDEXAMPLE";
    private static final String SK = "wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY";

    private SigV4AuthFilter filter;
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        SigV4CredentialProvider provider = accessKey -> AK.equals(accessKey)
                ? Optional.of(new SigV4Credentials(AK, SK, 7L))
                : Optional.empty();
        filter = new SigV4AuthFilter(providerOf(provider),
                Clock.fixed(Instant.parse("2026-12-01T18:14:02Z"), ZoneOffset.UTC));
        response = new MockHttpServletResponse();
    }

    private MockHttpServletRequest signedRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/mybucket/dir/hello.txt");
        request.setQueryString("list-type=2&prefix=a%20b");
        request.addHeader("Host", "localhost:38080");
        request.addHeader("x-amz-content-sha256",
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
        request.addHeader("x-amz-date", "20261201T181402Z");
        request.addHeader("Authorization", SigV4Verifier.ALGORITHM
                + " Credential=" + AK + "/20261201/us-east-1/s3/aws4_request"
                + ", SignedHeaders=host;x-amz-content-sha256;x-amz-date"
                + ", Signature=c317888a0013824afeb1300f64ab2ff9c7ad2b08631b2bf1618f821336e93291");
        return request;
    }

    @Test
    @DisplayName("验签通过：注入 X-User-Id 并打上 S3 标记")
    void shouldInjectUserId() throws Exception {
        MockHttpServletRequest request = signedRequest();
        AtomicReference<String> userIdSeenByDownstream = new AtomicReference<>();
        AtomicReference<Boolean> marked = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> {
            userIdSeenByDownstream.set(((jakarta.servlet.http.HttpServletRequest) req).getHeader("X-User-Id"));
            marked.set(S3RequestMarker.isS3((jakarta.servlet.http.HttpServletRequest) req));
        });

        assertEquals("7", userIdSeenByDownstream.get());
        assertTrue(marked.get());
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("未登记的 AK：403 InvalidAccessKeyId，下游不执行")
    void shouldRejectUnknownAccessKey() throws Exception {
        MockHttpServletRequest request = signedRequest();
        request.removeHeader("Authorization");
        request.addHeader("Authorization", SigV4Verifier.ALGORITHM
                + " Credential=NOPE/20261201/us-east-1/s3/aws4_request"
                + ", SignedHeaders=host;x-amz-content-sha256;x-amz-date"
                + ", Signature=c317888a0013824afeb1300f64ab2ff9c7ad2b08631b2bf1618f821336e93291");

        AtomicReference<Boolean> downstream = new AtomicReference<>(false);
        filter.doFilter(request, response, (req, res) -> downstream.set(true));

        assertFalse(downstream.get());
        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("InvalidAccessKeyId"));
    }

    @Test
    @DisplayName("签名不对：403 SignatureDoesNotMatch，响应是 XML")
    void shouldRejectBadSignatureAsXml() throws Exception {
        MockHttpServletRequest request = signedRequest();
        request.removeHeader("Authorization");
        request.addHeader("Authorization", SigV4Verifier.ALGORITHM
                + " Credential=" + AK + "/20261201/us-east-1/s3/aws4_request"
                + ", SignedHeaders=host;x-amz-content-sha256;x-amz-date"
                + ", Signature=deadbeef");

        filter.doFilter(request, response, (req, res) -> fail("下游不应该执行"));

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/xml"));
        assertTrue(response.getContentAsString().contains("SignatureDoesNotMatch"));
    }

    @Test
    @DisplayName("不是 SigV4 的请求原样放行，交给 JWT 路径")
    void shouldPassThroughNonSigV4() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/mybucket/a.txt");
        request.addHeader("Authorization", "Bearer x.y.z");
        AtomicReference<Boolean> downstream = new AtomicReference<>(false);

        filter.doFilter(request, response, (req, res) -> downstream.set(true));

        assertTrue(downstream.get());
        assertEquals(200, response.getStatus());
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        return new ObjectProvider<>() {
            @Override
            public T getObject(Object... args) {
                return value;
            }

            @Override
            public T getIfAvailable() {
                return value;
            }

            @Override
            public T getIfUnique() {
                return value;
            }

            @Override
            public T getObject() {
                return value;
            }
        };
    }
}
