package com.clouddisk.common.sigv4;

import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.exception.BaseException;
import jakarta.servlet.http.HttpServletRequest;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 从请求里拆出来的签名要素。两种入口共用一个形状。
 *
 * @param scopeDate      Credential 里的日期（yyyyMMdd），用于派生签名密钥
 * @param expiresSeconds presign 的 X-Amz-Expires；header 认证为 0
 */
public record SigV4Auth(boolean presigned, String accessKey, String scopeDate, String region,
        String service, String terminator, String signedHeaders, String signature,
        String amzDate, long expiresSeconds) {

    public String credentialScope() {
        return scopeDate + "/" + region + "/" + service + "/" + terminator;
    }

    /** @return null 表示这不是一个 SigV4 请求（继续交给 JWT 路径） */
    public static SigV4Auth parse(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.startsWith(SigV4Verifier.ALGORITHM + " ")) {
            return parseHeader(authorization, request);
        }
        Map<String, String> query = queryParams(request.getQueryString());
        if (SigV4Verifier.ALGORITHM.equals(query.get("X-Amz-Algorithm"))) {
            return parsePresigned(query);
        }
        return null;
    }

    private static SigV4Auth parseHeader(String authorization, HttpServletRequest request) {
        String body = authorization.substring(SigV4Verifier.ALGORITHM.length() + 1);
        Map<String, String> fields = new HashMap<>();
        for (String part : body.split(",")) {
            int eq = part.indexOf('=');
            if (eq > 0) {
                fields.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
            }
        }
        String[] scope = splitCredential(require(fields, "Credential"));
        // X-Amz-Date 是独立的请求头，不在 Authorization 里
        String amzDate = request.getHeader("X-Amz-Date");
        if (amzDate == null || amzDate.isBlank()) {
            throw new BaseException(S3ErrorCode.INVALID_ARGUMENT, "Missing X-Amz-Date");
        }
        return new SigV4Auth(false, scope[0], scope[1], scope[2], scope[3], scope[4],
                require(fields, "SignedHeaders"), require(fields, "Signature"), amzDate, 0);
    }

    private static SigV4Auth parsePresigned(Map<String, String> query) {
        String[] scope = splitCredential(require(query, "X-Amz-Credential"));
        long expires = parseLong(query.getOrDefault("X-Amz-Expires", "0"));
        return new SigV4Auth(true, scope[0], scope[1], scope[2], scope[3], scope[4],
                require(query, "X-Amz-SignedHeaders"), require(query, "X-Amz-Signature"),
                require(query, "X-Amz-Date"), expires);
    }

    private static String[] splitCredential(String credential) {
        String[] parts = credential.split("/");
        if (parts.length != 5) {
            throw new BaseException(S3ErrorCode.INVALID_ARGUMENT,
                    "Malformed Credential: " + credential);
        }
        return parts;
    }

    private static String require(Map<String, String> fields, String name) {
        String value = fields.get(name);
        if (value == null || value.isBlank()) {
            throw new BaseException(S3ErrorCode.INVALID_ARGUMENT, "Missing " + name);
        }
        return value;
    }

    private static long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new BaseException(S3ErrorCode.INVALID_ARGUMENT, "Invalid X-Amz-Expires");
        }
    }

    static Map<String, String> queryParams(String rawQuery) {
        Map<String, String> params = new HashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return params;
        }
        for (String part : rawQuery.split("&")) {
            int eq = part.indexOf('=');
            String name = eq < 0 ? part : part.substring(0, eq);
            String value = eq < 0 ? "" : part.substring(eq + 1);
            params.put(decode(name), decode(value));
        }
        return params;
    }

    private static String decode(String value) {
        return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8);
    }
}
