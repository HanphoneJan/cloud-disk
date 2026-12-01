package com.clouddisk.common.sigv4;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SigV4 的规范请求（canonical request）。
 *
 * <p>规则按 AWS 文档与 botocore 的 S3 实现对齐，容易写错的几处：
 * <ul>
 *   <li>路径用客户端发出的那份编码，**不做**二次编码；</li>
 *   <li>query 按编码后的名字、再按值排序；</li>
 *   <li>header 名小写，值 trim 后把连续空白压成一个空格；</li>
 *   <li>presign 时签名本身（X-Amz-Signature）不进规范请求。</li>
 * </ul>
 */
public final class SigV4CanonicalRequest {

    private SigV4CanonicalRequest() {
    }

    public static String build(String method, String rawPath, String rawQuery,
            Map<String, String> headers, String signedHeaders, String payloadHash) {
        String canonicalUri = rawPath == null || rawPath.isEmpty() ? "/" : rawPath;
        String canonicalQuery = canonicalQuery(rawQuery);
        String canonicalHeaders = canonicalHeaders(headers, signedHeaders);
        return String.join("\n",
                method,
                canonicalUri,
                canonicalQuery,
                canonicalHeaders,
                signedHeaders,
                payloadHash);
    }

    /** 按名字（再按值）排序的规范 query；X-Amz-Signature 不参与。 */
    public static String canonicalQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return "";
        }
        List<String[]> pairs = new ArrayList<>();
        for (String part : rawQuery.split("&")) {
            if (part.isEmpty()) {
                continue;
            }
            int eq = part.indexOf('=');
            String name = eq < 0 ? part : part.substring(0, eq);
            String value = eq < 0 ? "" : part.substring(eq + 1);
            name = awsEncode(decode(name));
            value = awsEncode(decode(value));
            if ("X-Amz-Signature".equals(name)) {
                continue;
            }
            pairs.add(new String[] {name, value});
        }
        pairs.sort(Comparator.<String[], String>comparing(p -> p[0]).thenComparing(p -> p[1]));
        StringBuilder sb = new StringBuilder();
        for (String[] pair : pairs) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(pair[0]).append('=').append(pair[1]);
        }
        return sb.toString();
    }

    public static String canonicalHeaders(Map<String, String> headers, String signedHeaders) {
        StringBuilder sb = new StringBuilder();
        for (String name : signedHeaders.split(";")) {
            String key = name.trim().toLowerCase();
            if (key.isEmpty()) {
                continue;
            }
            String value = headers.get(key);
            sb.append(key).append(':')
                    .append(value == null ? "" : normalizeValue(value))
                    .append('\n');
        }
        return sb.toString();
    }

    static String normalizeValue(String value) {
        return value.trim().replaceAll("\\s+", " ");
    }

    /** AWS 的 URI 编码：只保留 A-Z a-z 0-9 - _ . ~，其余按 UTF-8 逐字节 %XX。 */
    public static String awsEncode(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '~') {
                sb.append((char) c);
            } else {
                sb.append('%').append(String.format("%02X", c));
            }
        }
        return sb.toString();
    }

    /**
     * 解码 query 的分量。把 {@code +} 当字面量而不是空格：SigV4 的客户端
     * 一律把空格编码成 %20，出现 + 才是真的加号。
     */
    static String decode(String value) {
        return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    /** 从请求头里取签名用到的那些头的值，键统一小写。 */
    public static Map<String, String> headerMap(java.util.function.Function<String, String> getter,
            String signedHeaders) {
        Map<String, String> headers = new LinkedHashMap<>();
        for (String name : signedHeaders.split(";")) {
            String key = name.trim().toLowerCase();
            if (!key.isEmpty()) {
                headers.put(key, getter.apply(key));
            }
        }
        return headers;
    }
}
