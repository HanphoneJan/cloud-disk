package com.clouddisk.storage.util;

import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.exception.BaseException;
import com.clouddisk.storage.dto.CompleteMultipartUploadRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 解析 S3 客户端发来的 XML 请求体。
 *
 * <p>为什么不交给 Jackson 的 XML 转换器：boto3 / aws-cli 给
 * {@code CompleteMultipartUpload} 的 Content-Type 是
 * {@code application/octet-stream}，Spring 选不到 XML 转换器，直接 415。
 * 这里按结构取字段，既不依赖 Content-Type，也不引额外依赖。
 */
public final class S3Xml {

    private static final Pattern PART = Pattern.compile(
            "<Part>(.*?)</Part>", Pattern.DOTALL);
    private static final Pattern PART_NUMBER = Pattern.compile(
            "<PartNumber>\\s*(\\d+)\\s*</PartNumber>");
    private static final Pattern ETAG = Pattern.compile(
            "<ETag>\\s*\"?([^<\"]+)\"?\\s*</ETag>");
    private static final Pattern KEY = Pattern.compile(
            "<Key>(.*?)</Key>", Pattern.DOTALL);

    private S3Xml() {
    }

    public static boolean looksLikeXml(String body) {
        return body != null && body.trim().startsWith("<");
    }

    public static CompleteMultipartUploadRequest completeMultipart(String xml) {
        CompleteMultipartUploadRequest request = new CompleteMultipartUploadRequest();
        List<CompleteMultipartUploadRequest.PartInfo> parts = new ArrayList<>();
        Matcher partMatcher = PART.matcher(xml);
        while (partMatcher.find()) {
            String chunk = partMatcher.group(1);
            Matcher numberMatcher = PART_NUMBER.matcher(chunk);
            Matcher etagMatcher = ETAG.matcher(chunk);
            if (!numberMatcher.find() || !etagMatcher.find()) {
                throw new BaseException(S3ErrorCode.INVALID_ARGUMENT,
                        "Malformed CompleteMultipartUpload: missing PartNumber/ETag");
            }
            CompleteMultipartUploadRequest.PartInfo part =
                    new CompleteMultipartUploadRequest.PartInfo();
            part.setPartNumber(Integer.parseInt(numberMatcher.group(1)));
            part.setEtag(etagMatcher.group(1));
            parts.add(part);
        }
        if (parts.isEmpty()) {
            throw new BaseException(S3ErrorCode.INVALID_ARGUMENT,
                    "Malformed CompleteMultipartUpload: no <Part> found");
        }
        request.setParts(parts);
        return request;
    }

    public static List<String> deleteKeys(String xml) {
        List<String> keys = new ArrayList<>();
        Matcher matcher = KEY.matcher(xml);
        while (matcher.find()) {
            keys.add(unescape(matcher.group(1)));
        }
        return keys;
    }

    private static String unescape(String value) {
        return value.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
    }
}
