package com.clouddisk.storage.util;

import com.clouddisk.common.exception.BaseException;
import com.clouddisk.storage.dto.CompleteMultipartUploadRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * boto3 给分片完成与批量删除发的 Content-Type 是 {@code application/octet-stream}，
 * Spring 的 XML 转换器选不到，所以这里按 body 形状解析。这份测试钉住解析本身。
 */
@DisplayName("S3Xml — 解析 S3 客户端的 XML 请求体")
class S3XmlTest {

    @Test
    @DisplayName("识别 XML 形状")
    void shouldDetectXml() {
        assertTrue(S3Xml.looksLikeXml("  <Delete/>"));
        assertFalse(S3Xml.looksLikeXml("{\"objects\":[]}"));
        assertFalse(S3Xml.looksLikeXml(null));
    }

    @Test
    @DisplayName("CompleteMultipartUpload：取 PartNumber 与去掉引号的 ETag")
    void shouldParseCompleteParts() {
        String xml = "<CompleteMultipartUpload>"
                + "<Part><PartNumber>1</PartNumber><ETag>\"etag-1\"</ETag></Part>"
                + "<Part><PartNumber>2</PartNumber><ETag>etag-2</ETag></Part>"
                + "</CompleteMultipartUpload>";

        CompleteMultipartUploadRequest request = S3Xml.completeMultipart(xml);

        assertEquals(2, request.getParts().size());
        assertEquals(1, request.getParts().get(0).getPartNumber());
        assertEquals("etag-1", request.getParts().get(0).getEtag());
        assertEquals("etag-2", request.getParts().get(1).getEtag());
    }

    @Test
    @DisplayName("CompleteMultipartUpload 没有 Part：400 InvalidArgument")
    void shouldRejectEmptyComplete() {
        BaseException e = assertThrows(BaseException.class,
                () -> S3Xml.completeMultipart("<CompleteMultipartUpload/>"));
        assertEquals("InvalidArgument", e.getErrorCode().getCode());
    }

    @Test
    @DisplayName("Delete：取出所有 Key 并反转义")
    void shouldParseDeleteKeys() {
        String xml = "<Delete><Object><Key>a.txt</Key></Object>"
                + "<Object><Key>dir/b&amp;c.txt</Key></Object></Delete>";

        assertEquals(List.of("a.txt", "dir/b&c.txt"), S3Xml.deleteKeys(xml));
    }
}
