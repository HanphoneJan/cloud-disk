package com.clouddisk.common.sigv4;

import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.exception.BaseException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 向量不是手算的：同一组请求先用 botocore 的 {@code S3SigV4Auth}
 * 签出 Authorization / presign URL，再把结果钉在这里。这等于拿 Python 的
 * 官方实现给 Java 这份验签器对拍 —— 自己签、自己验会一起错。
 *
 * <p>时间由注入的 {@link Clock} 固定，向量不会随运行时间失效。
 */
@DisplayName("SigV4Verifier — 用 botocore 的签名向量对拍")
class SigV4VerifierTest {

    private static final String AK = "AKIDEXAMPLE";
    private static final String SK = "wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY";
    private static final String HOST = "localhost:38080";

    /** botocore 在 2026-12-01T18:14:02Z 签出的 GET 请求。 */
    private static final String HEADER_DATE = "20261201T181402Z";
    private static final String HEADER_SIGNATURE =
            "c317888a0013824afeb1300f64ab2ff9c7ad2b08631b2bf1618f821336e93291";

    /** botocore 在 2026-12-01T18:14:25Z 签出的 presign GET，ExpiresIn=300。 */
    private static final String PRESIGN_DATE = "20261201T181425Z";
    private static final String PRESIGN_SIGNATURE =
            "fbccf7ed544535e5676fc98eada993be4643b3050b2f554d7f069055e03a439b";

    private static final String EMPTY_SHA256 =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    private SigV4Verifier verifierAt(String instant) {
        return new SigV4Verifier(Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }

    private MockHttpServletRequest headerSignedRequest() {
        MockHttpServletRequest request =
                new MockHttpServletRequest("GET", "/mybucket/dir/hello.txt");
        request.setQueryString("list-type=2&prefix=a%20b");
        request.addHeader("Host", HOST);
        request.addHeader("x-amz-content-sha256", EMPTY_SHA256);
        request.addHeader("x-amz-date", HEADER_DATE);
        request.addHeader("Authorization", SigV4Verifier.ALGORITHM
                + " Credential=" + AK + "/20261201/us-east-1/s3/aws4_request"
                + ", SignedHeaders=host;x-amz-content-sha256;x-amz-date"
                + ", Signature=" + HEADER_SIGNATURE);
        return request;
    }

    private MockHttpServletRequest presignedRequest() {
        MockHttpServletRequest request =
                new MockHttpServletRequest("GET", "/mybucket/dir/hello.txt");
        request.setQueryString("X-Amz-Algorithm=AWS4-HMAC-SHA256"
                + "&X-Amz-Credential=AKIDEXAMPLE%2F20261201%2Fus-east-1%2Fs3%2Faws4_request"
                + "&X-Amz-Date=" + PRESIGN_DATE
                + "&X-Amz-Expires=300"
                + "&X-Amz-SignedHeaders=host"
                + "&X-Amz-Signature=" + PRESIGN_SIGNATURE);
        request.addHeader("Host", HOST);
        return request;
    }

    @Test
    @DisplayName("Authorization 头的签名与 botocore 一致")
    void shouldVerifyHeaderSignature() {
        SigV4Auth auth = verifierAt("2026-12-01T18:14:02Z")
                .verify(headerSignedRequest(), new SigV4Credentials(AK, SK, 7L));

        assertEquals(AK, auth.accessKey());
        assertEquals("us-east-1", auth.region());
        assertFalse(auth.presigned());
    }

    @Test
    @DisplayName("presign query 的签名与 botocore 一致")
    void shouldVerifyPresignedSignature() {
        SigV4Auth auth = verifierAt("2026-12-01T18:14:25Z")
                .verify(presignedRequest(), new SigV4Credentials(AK, SK, 7L));

        assertTrue(auth.presigned());
        assertEquals(300, auth.expiresSeconds());
    }

    @Test
    @DisplayName("篡改签名返回 SignatureDoesNotMatch")
    void shouldRejectTamperedSignature() {
        MockHttpServletRequest request = headerSignedRequest();
        request.removeHeader("Authorization");
        request.addHeader("Authorization", SigV4Verifier.ALGORITHM
                + " Credential=" + AK + "/20261201/us-east-1/s3/aws4_request"
                + ", SignedHeaders=host;x-amz-content-sha256;x-amz-date"
                + ", Signature=0000000000000000000000000000000000000000000000000000000000000000");

        BaseException e = assertThrows(BaseException.class, () -> verifierAt("2026-12-01T18:14:02Z")
                .verify(request, new SigV4Credentials(AK, SK, 7L)));
        assertEquals(S3ErrorCode.SIGNATURE_DOES_NOT_MATCH, e.getErrorCode());
    }

    @Test
    @DisplayName("密钥不对返回 SignatureDoesNotMatch")
    void shouldRejectWrongSecret() {
        BaseException e = assertThrows(BaseException.class, () -> verifierAt("2026-12-01T18:14:02Z")
                .verify(headerSignedRequest(), new SigV4Credentials(AK, SK + "-wrong", 7L)));
        assertEquals(S3ErrorCode.SIGNATURE_DOES_NOT_MATCH, e.getErrorCode());
    }

    @Test
    @DisplayName("时钟偏移超过 15 分钟返回 RequestTimeTooSkewed")
    void shouldRejectClockSkew() {
        BaseException e = assertThrows(BaseException.class, () -> verifierAt("2026-12-01T18:30:00Z")
                .verify(headerSignedRequest(), new SigV4Credentials(AK, SK, 7L)));
        assertEquals(S3ErrorCode.REQUEST_TIME_TOO_SKEWED, e.getErrorCode());
    }

    @Test
    @DisplayName("presign 过期返回 AccessDenied")
    void shouldRejectExpiredPresign() {
        Instant expired = Instant.parse("2026-12-01T18:14:25Z").plus(Duration.ofSeconds(301));
        BaseException e = assertThrows(BaseException.class,
                () -> new SigV4Verifier(Clock.fixed(expired, ZoneOffset.UTC))
                        .verify(presignedRequest(), new SigV4Credentials(AK, SK, 7L)));
        assertEquals(S3ErrorCode.ACCESS_DENIED, e.getErrorCode());
    }

    @Test
    @DisplayName("不是 SigV4 的请求返回 null，交给 JWT 路径")
    void shouldIgnoreNonSigV4Request() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/mybucket/a.txt");
        request.addHeader("Authorization", "Bearer some.jwt.token");
        assertNull(SigV4Auth.parse(request));
    }

    @Test
    @DisplayName("规范 query：排序、编码、剔除 X-Amz-Signature")
    void shouldCanonicalizeQuery() {
        assertEquals("a=1&b=%20x",
                SigV4CanonicalRequest.canonicalQuery("b=%20x&X-Amz-Signature=deadbeef&a=1"));
        assertEquals("", SigV4CanonicalRequest.canonicalQuery(null));
    }

    @Test
    @DisplayName("AWS 编码只保留非保留字符")
    void shouldEncodeAwsStyle() {
        assertEquals("a%20b%2Fc~d", SigV4CanonicalRequest.awsEncode("a b/c~d"));
    }
}
