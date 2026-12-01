package com.clouddisk.common.sigv4;

import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.exception.BaseException;
import jakarta.servlet.http.HttpServletRequest;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;

/**
 * S3 SigV4 验签。只做验证，不签发 —— 浏览器那条路径继续用 JWT。
 *
 * <p>支持两种认证入口：
 * <ul>
 *   <li>Authorization 头：{@code AWS4-HMAC-SHA256 Credential=…, SignedHeaders=…, Signature=…}</li>
 *   <li>presign query：{@code X-Amz-Algorithm / X-Amz-Credential / X-Amz-Date / X-Amz-Expires /
 *       X-Amz-SignedHeaders / X-Amz-Signature}</li>
 * </ul>
 */
public final class SigV4Verifier {

    public static final String ALGORITHM = "AWS4-HMAC-SHA256";
    private static final Duration MAX_CLOCK_SKEW = Duration.ofMinutes(15);
    private static final long MAX_PRESIGN_SECONDS = 7L * 24 * 3600;
    private static final DateTimeFormatter AMZ_DATE =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
    private static final DateTimeFormatter SCOPE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final Clock clock;

    public SigV4Verifier() {
        this(Clock.systemUTC());
    }

    /** 测试用：把「现在」钉住，才能拿固定向量比对。 */
    public SigV4Verifier(Clock clock) {
        this.clock = clock;
    }
    /**
     * @throws BaseException 验签失败，错误码是 S3 语义的
     */
    public SigV4Auth verify(HttpServletRequest request, SigV4Credentials credentials) {
        SigV4Auth auth = SigV4Auth.parse(request);
        if (auth == null) {
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "Request is not signed with SigV4");
        }
        if (!"s3".equals(auth.service()) || !"aws4_request".equals(auth.terminator())) {
            throw new BaseException(S3ErrorCode.INVALID_ARGUMENT,
                    "Unexpected credential scope: " + auth.credentialScope());
        }

        Instant requestTime = parseAmzDate(auth.amzDate());
        checkTimeWindow(auth, requestTime);

        String signedHeaders = auth.signedHeaders();
        Map<String, String> headers = SigV4CanonicalRequest.headerMap(request::getHeader, signedHeaders);
        String payloadHash = payloadHash(request, auth);

        String canonicalRequest = SigV4CanonicalRequest.build(
                request.getMethod(),
                request.getRequestURI(),
                request.getQueryString(),
                headers,
                signedHeaders,
                payloadHash);
        String stringToSign = stringToSign(auth.amzDate(), auth.credentialScope(), canonicalRequest);
        String expected = sign(credentials.secretKey(), auth.scopeDate(), auth.region(),
                auth.service(), stringToSign);

        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                auth.signature().toLowerCase().getBytes(StandardCharsets.UTF_8))) {
            throw new BaseException(S3ErrorCode.SIGNATURE_DOES_NOT_MATCH,
                    "The request signature we calculated does not match the signature you provided.");
        }
        return auth;
    }

    private void checkTimeWindow(SigV4Auth auth, Instant requestTime) {
        Instant now = clock.instant();
        if (auth.presigned()) {
            if (auth.expiresSeconds() < 1 || auth.expiresSeconds() > MAX_PRESIGN_SECONDS) {
                throw new BaseException(S3ErrorCode.INVALID_ARGUMENT, "Invalid X-Amz-Expires");
            }
            if (requestTime.isAfter(now.plus(MAX_CLOCK_SKEW))) {
                throw new BaseException(S3ErrorCode.REQUEST_TIME_TOO_SKEWED,
                        "The difference between the request time and the current time is too large.");
            }
            if (now.isAfter(requestTime.plusSeconds(auth.expiresSeconds()))) {
                throw new BaseException(S3ErrorCode.ACCESS_DENIED, "Request has expired");
            }
            return;
        }
        long skew = Math.abs(Duration.between(requestTime, now).getSeconds());
        if (skew > MAX_CLOCK_SKEW.getSeconds()) {
            throw new BaseException(S3ErrorCode.REQUEST_TIME_TOO_SKEWED,
                    "The difference between the request time and the current time is too large.");
        }
    }

    private String payloadHash(HttpServletRequest request, SigV4Auth auth) {
        String header = request.getHeader("x-amz-content-sha256");
        if (header != null && !header.isBlank()) {
            return header.trim();
        }
        if (auth.presigned()) {
            return "UNSIGNED-PAYLOAD";
        }
        // 客户端没声明就按未签名载荷处理：初版不重算 body 哈希
        return "UNSIGNED-PAYLOAD";
    }

    public static String stringToSign(String amzDate, String scope, String canonicalRequest) {
        return ALGORITHM + "\n" + amzDate + "\n" + scope + "\n" + sha256Hex(canonicalRequest);
    }

    static String sign(String secret, String scopeDate, String region, String service,
            String stringToSign) {
        byte[] kDate = hmac(("AWS4" + secret).getBytes(StandardCharsets.UTF_8), scopeDate);
        byte[] kRegion = hmac(kDate, region);
        byte[] kService = hmac(kRegion, service);
        byte[] kSigning = hmac(kService, "aws4_request");
        return hex(hmac(kSigning, stringToSign));
    }

    static Instant parseAmzDate(String amzDate) {
        try {
            return LocalDateTime.parse(amzDate, AMZ_DATE).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            throw new BaseException(S3ErrorCode.INVALID_ARGUMENT, "Invalid X-Amz-Date: " + amzDate);
        }
    }

    public static String scopeDateOf(Instant instant) {
        return SCOPE_DATE.format(instant.atZone(ZoneOffset.UTC));
    }

    private static byte[] hmac(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return hex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16))
                    .append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
