package com.clouddisk.storage.controller;

import com.clouddisk.common.exception.GlobalExceptionHandler;
import com.clouddisk.common.sigv4.S3RequestMarker;
import com.clouddisk.common.storage.DeleteResult;
import com.clouddisk.storage.dto.ObjectData;
import com.clouddisk.storage.dto.PresignedUrlResponse;
import com.clouddisk.storage.dto.UploadInitResponse;
import com.clouddisk.storage.service.ObjectService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayInputStream;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * ObjectController API 测试。
 * 注意: {*objectKey} 路径变量会捕获前导 /，所以 objectKey 实际值为 "/file.txt" 而非 "file.txt"。
 */
@DisplayName("ObjectController API 测试")
class ObjectControllerTest {

    private MockMvc mockMvc;
    private ObjectService objectService;

    @BeforeEach
    void setUp() {
        objectService = mock(ObjectService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new ObjectController(objectService, new com.fasterxml.jackson.databind.ObjectMapper()))
                .setControllerAdvice(new GlobalExceptionHandler())
                .defaultRequest(get("/").accept(MediaType.APPLICATION_JSON))
                .build();
    }

    @Nested
    @DisplayName("PUT /{bucket}/{*objectKey} — 上传对象")
    class PutObject {

        @Test
        @DisplayName("小文件即时上传返回 200")
        void shouldReturn200ForInstantUpload() throws Exception {
            when(objectService.putObject(eq("my-bucket"), eq("/file.txt"), any(), any(), anyLong(), any(), any()))
                    .thenReturn(UploadInitResponse.instant("/file.txt", "etag-123"));

            mockMvc.perform(put("/{bucket}/{objectKey}", "my-bucket", "file.txt")
                            .accept(MediaType.APPLICATION_JSON)
                            .contentType("text/plain")
                            .content("Hello, World!"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.objectKey").value("/file.txt"))
                    .andExpect(jsonPath("$.data.etag").value("etag-123"))
                    .andExpect(jsonPath("$.data.instant").value(true));
        }

        @Test
        @DisplayName("大文件异步上传返回 201")
        void shouldReturn201ForAsyncUpload() throws Exception {
            when(objectService.putObject(eq("my-bucket"), eq("/large.bin"), any(), any(), anyLong(), any(), any()))
                    .thenReturn(UploadInitResponse.uploaded("/large.bin", "pending"));

            mockMvc.perform(put("/{bucket}/{objectKey}", "my-bucket", "large.bin")
                            .accept(MediaType.APPLICATION_JSON)
                            .contentType("application/octet-stream")
                            .content(new byte[100]))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.instant").value(false));
        }

        @Test
        @DisplayName("带嵌套路径的对象键")
        void shouldHandleNestedObjectKey() throws Exception {
            when(objectService.putObject(eq("my-bucket"), eq("/a/b/c.txt"), any(), any(), anyLong(), any(), any()))
                    .thenReturn(UploadInitResponse.instant("/a/b/c.txt", "etag-nested"));

            mockMvc.perform(put("/{bucket}/{objectKey}", "my-bucket", "a/b/c.txt")
                            .accept(MediaType.APPLICATION_JSON)
                            .contentType("text/plain")
                            .content("nested"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.objectKey").value("/a/b/c.txt"))
                    .andExpect(jsonPath("$.data.etag").value("etag-nested"));
        }

        @Test
        @DisplayName("可携带 X-User-Id 上传")
        void shouldUploadWithUserId() throws Exception {
            when(objectService.putObject(eq("my-bucket"), eq("/file.txt"), any(), any(), anyLong(), any(), eq(42L)))
                    .thenReturn(UploadInitResponse.instant("/file.txt", "etag"));

            mockMvc.perform(put("/{bucket}/{objectKey}", "my-bucket", "file.txt")
                            .accept(MediaType.APPLICATION_JSON)
                            .contentType("text/plain")
                            .header("X-User-Id", "42")
                            .content("content"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }
    }

    @Nested
    @DisplayName("GET /{bucket}/{*objectKey} — 下载对象")
    class GetObject {

        @Test
        @DisplayName("默认返回 302 跳转至预签名 URL")
        void shouldReturn302WithPresignedUrl() throws Exception {
            String presignedUrl = "http://localhost:39000/my-bucket/file.txt?X-Amz-Signature=abc123";
            when(objectService.getPresignedDownloadUrl("my-bucket", "/file.txt", 300))
                    .thenReturn(presignedUrl);

            mockMvc.perform(get("/{bucket}/{objectKey}", "my-bucket", "file.txt"))
                    .andExpect(status().isFound())
                    .andExpect(header().string("Location", presignedUrl));
        }

        @Test
        @DisplayName("嵌套路径返回 302 跳转")
        void shouldReturn302ForNestedPath() throws Exception {
            String presignedUrl = "http://localhost:39000/my-bucket/a/b/c.txt?X-Amz-Signature=abc123";
            when(objectService.getPresignedDownloadUrl("my-bucket", "/a/b/c.txt", 300))
                    .thenReturn(presignedUrl);

            mockMvc.perform(get("/{bucket}/{objectKey}", "my-bucket", "a/b/c.txt"))
                    .andExpect(status().isFound())
                    .andExpect(header().string("Location", presignedUrl));
        }

        @Test
        @DisplayName("?proxy=true 回退到代理模式")
        void shouldFallbackToProxyWhenProxyParam() throws Exception {
            byte[] content = "Hello, Binary!".getBytes();
            ObjectData data = ObjectData.builder()
                    .inputStream(new ByteArrayInputStream(content))
                    .etag("etag-download")
                    .size(content.length)
                    .contentType("text/plain")
                    .build();

            when(objectService.getObjectWithMeta("my-bucket", "/file.txt")).thenReturn(data);

            mockMvc.perform(get("/{bucket}/{objectKey}", "my-bucket", "file.txt")
                            .param("proxy", "true"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("ETag", "etag-download"))
                    .andExpect(header().string("Content-Type", "text/plain"))
                    .andExpect(header().exists("Content-Length"));
        }

        @Test
        @DisplayName("存储后端不支持预签名时回退到代理模式")
        void shouldFallbackToProxyWhenUnsupported() throws Exception {
            byte[] content = {0x01, 0x02, 0x03};
            ObjectData data = ObjectData.builder()
                    .inputStream(new ByteArrayInputStream(content))
                    .etag("bin-etag")
                    .size(content.length)
                    .contentType(null)
                    .build();

            when(objectService.getPresignedDownloadUrl("my-bucket", "/data.bin", 300))
                    .thenThrow(new UnsupportedOperationException("Local storage"));
            when(objectService.getObjectWithMeta("my-bucket", "/data.bin")).thenReturn(data);

            mockMvc.perform(get("/{bucket}/{objectKey}", "my-bucket", "data.bin"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Type", "application/octet-stream"));
        }

        @Test
        @DisplayName("代理模式 Content-Type 缺失时默认 application/octet-stream")
        void shouldDefaultContentTypeInProxyMode() throws Exception {
            byte[] content = {0x01, 0x02, 0x03};
            ObjectData data = ObjectData.builder()
                    .inputStream(new ByteArrayInputStream(content))
                    .etag("bin-etag")
                    .size(content.length)
                    .contentType(null)
                    .build();

            when(objectService.getObjectWithMeta("my-bucket", "/data.bin")).thenReturn(data);

            mockMvc.perform(get("/{bucket}/{objectKey}", "my-bucket", "data.bin")
                            .param("proxy", "true"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Type", "application/octet-stream"));
        }
    }

    @Nested
    @DisplayName("DELETE /{bucket}/{*objectKey} — 删除对象")
    class DeleteObject {

        @Test
        @DisplayName("正常删除返回成功")
        void shouldDeleteSuccessfully() throws Exception {
            doNothing().when(objectService).deleteObject("my-bucket", "/file.txt");

            mockMvc.perform(delete("/{bucket}/{objectKey}", "my-bucket", "file.txt")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }

        @Test
        @DisplayName("删除带嵌套路径的对象")
        void shouldDeleteNestedKey() throws Exception {
            doNothing().when(objectService).deleteObject("my-bucket", "/a/b/c.txt");

            mockMvc.perform(delete("/{bucket}/{objectKey}", "my-bucket", "a/b/c.txt")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }
    }

    @Nested
    @DisplayName("POST /{bucket}/{*objectKey}?presigned-url — 生成预签名 URL")
    class GeneratePresignedUrl {

        @Test
        @DisplayName("GET 预签名 URL 生成成功")
        void shouldGeneratePresignedUrlForGet() throws Exception {
            when(objectService.generatePresignedUrl("my-bucket", "/file.txt", "GET", 3600))
                    .thenReturn(PresignedUrlResponse.builder()
                            .url("http://localhost:39000/my-bucket/file.txt?X-Amz-Algorithm=...")
                            .expiresIn(3600)
                            .method("GET")
                            .bucket("my-bucket")
                            .objectKey("file.txt")
                            .build());

            mockMvc.perform(post("/{bucket}/{objectKey}", "my-bucket", "file.txt")
                            .param("presigned-url", "")
                            .param("method", "GET")
                            .param("expiry", "3600")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.url").isNotEmpty())
                    .andExpect(jsonPath("$.data.method").value("GET"))
                    .andExpect(jsonPath("$.data.expiresIn").value(3600));
        }

        @Test
        @DisplayName("PUT 预签名 URL 生成成功")
        void shouldGeneratePresignedUrlForPut() throws Exception {
            when(objectService.generatePresignedUrl("my-bucket", "/file.txt", "PUT", 1800))
                    .thenReturn(PresignedUrlResponse.builder()
                            .url("http://localhost:39000/my-bucket/file.txt?X-Amz-Algorithm=...")
                            .expiresIn(1800)
                            .method("PUT")
                            .bucket("my-bucket")
                            .objectKey("file.txt")
                            .build());

            mockMvc.perform(post("/{bucket}/{objectKey}", "my-bucket", "file.txt")
                            .param("presigned-url", "")
                            .param("method", "PUT")
                            .param("expiry", "1800")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.method").value("PUT"))
                    .andExpect(jsonPath("$.data.expiresIn").value(1800));
        }

        @Test
        @DisplayName("默认参数 (GET, 3600s)")
        void shouldUseDefaultValues() throws Exception {
            when(objectService.generatePresignedUrl("my-bucket", "/file.txt", "GET", 3600))
                    .thenReturn(PresignedUrlResponse.builder()
                            .url("http://localhost:39000/my-bucket/file.txt?X-Amz-Algorithm=...")
                            .expiresIn(3600)
                            .method("GET")
                            .bucket("my-bucket")
                            .objectKey("file.txt")
                            .build());

            mockMvc.perform(post("/{bucket}/{objectKey}", "my-bucket", "file.txt")
                            .param("presigned-url", "")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.method").value("GET"))
                    .andExpect(jsonPath("$.data.expiresIn").value(3600));
        }

        @Test
        @DisplayName("无效的 method 参数返回 400")
        void shouldRejectInvalidMethod() throws Exception {
            mockMvc.perform(post("/{bucket}/{objectKey}", "my-bucket", "file.txt")
                            .param("presigned-url", "")
                            .param("method", "DELETE")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(400));
        }

        @Test
        @DisplayName("expiry 超出范围返回 400")
        void shouldRejectOutOfRangeExpiry() throws Exception {
            mockMvc.perform(post("/{bucket}/{objectKey}", "my-bucket", "file.txt")
                            .param("presigned-url", "")
                            .param("expiry", "9999999")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(400));
        }
    }

    @Nested
    @DisplayName("SigV4 请求走 S3 语义")
    class S3Semantics {

        @Test
        @DisplayName("PutObject：200 + ETag 头，无 JSON 体")
        void putReturns200WithEtag() throws Exception {
            when(objectService.putObject(eq("my-bucket"), eq("/file.txt"), any(), any(), anyLong(), any(), any()))
                    .thenReturn(UploadInitResponse.instant("/file.txt", "etag-123"));

            mockMvc.perform(put("/{bucket}/{objectKey}", "my-bucket", "file.txt")
                            .requestAttr(S3RequestMarker.ATTRIBUTE, Boolean.TRUE)
                            .contentType("text/plain")
                            .content("data"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("ETag", "\"etag-123\""))
                    .andExpect(content().string(""));
        }

        @Test
        @DisplayName("DeleteObject：204，无响应体")
        void deleteReturns204() throws Exception {
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .delete("/{bucket}/{objectKey}", "my-bucket", "file.txt")
                            .requestAttr(S3RequestMarker.ATTRIBUTE, Boolean.TRUE))
                    .andExpect(status().isNoContent())
                    .andExpect(content().string(""));
        }

        @Test
        @DisplayName("DeleteObjects：返回 S3 的 DeleteResult XML")
        void batchDeleteReturnsXml() throws Exception {
            when(objectService.deleteObjects("my-bucket", java.util.List.of("a.txt")))
                    .thenReturn(DeleteResult.success(java.util.List.of("a.txt")));

            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .post("/{bucket}", "my-bucket")
                            .param("delete", "")
                            .requestAttr(S3RequestMarker.ATTRIBUTE, Boolean.TRUE)
                            .contentType(MediaType.APPLICATION_XML)
                            .content("<Delete><Object><Key>a.txt</Key></Object></Delete>"))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_XML))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "<Deleted><Key>a.txt</Key></Deleted>")));
        }

        @Test
        @DisplayName("DeleteObjects：部分失败时 XML 同时带 Deleted 与 Error")
        void batchDeletePartialFailureReturnsXmlErrors() throws Exception {
            DeleteResult result = new DeleteResult();
            result.addDeleted("a.txt");
            result.addError("b.txt", "AccessDenied: denied");
            when(objectService.deleteObjects("my-bucket", java.util.List.of("a.txt", "b.txt")))
                    .thenReturn(result);

            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .post("/{bucket}", "my-bucket")
                            .param("delete", "")
                            .requestAttr(S3RequestMarker.ATTRIBUTE, Boolean.TRUE)
                            .contentType(MediaType.APPLICATION_XML)
                            .content("<Delete><Object><Key>a.txt</Key></Object><Object><Key>b.txt</Key></Object></Delete>"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "<Deleted><Key>a.txt</Key></Deleted>")))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "<Error><Key>b.txt</Key><Code>InternalError</Code><Message>AccessDenied: denied</Message></Error>")));
        }

        @Test
        @DisplayName("DeleteObjects：JSON 响应带 Deleted 与 Errors，供 metadata 内部调用判断逐 key 结果")
        void batchDeleteJsonIncludesErrors() throws Exception {
            DeleteResult result = new DeleteResult();
            result.addDeleted("a.txt");
            result.addError("b.txt", "io error");
            when(objectService.deleteObjects("my-bucket", java.util.List.of("a.txt", "b.txt")))
                    .thenReturn(result);

            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .post("/{bucket}", "my-bucket")
                            .param("delete", "")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"objects\":[{\"key\":\"a.txt\"},{\"key\":\"b.txt\"}]}"))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$['data']['Deleted'][0]").value("a.txt"))
                    .andExpect(jsonPath("$['data']['Errors']['b.txt']").value("io error"));
        }

        @Test
        @DisplayName("GetObject 抛 NoSuchKey：回 S3 XML 错误")
        void getErrorReturnsXml() throws Exception {
            when(objectService.getObjectWithMeta("my-bucket", "/missing.txt"))
                    .thenThrow(new com.clouddisk.common.exception.ObjectNotFoundException("/missing.txt"));

            mockMvc.perform(get("/{bucket}/{objectKey}", "my-bucket", "missing.txt")
                            .requestAttr(S3RequestMarker.ATTRIBUTE, Boolean.TRUE))
                    .andExpect(status().isNotFound())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_XML))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "<Code>NoSuchKey</Code>")));
        }

        @Test
        @DisplayName("CopyObject：认 x-amz-copy-source，回 CopyObjectResult XML")
        void copyReturnsXml() throws Exception {
            when(objectService.copyObject(anyString(), anyString(), anyString(), anyString(), any()))
                    .thenReturn(java.util.Map.of("etag", "etag-copy"));

            mockMvc.perform(put("/{bucket}/{objectKey}", "my-bucket", "copy.txt")
                            .requestAttr(S3RequestMarker.ATTRIBUTE, Boolean.TRUE)
                            .header("x-amz-copy-source", "/src-bucket/a.txt"))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_XML))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "<CopyObjectResult")))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "<ETag>\"etag-copy\"</ETag>")));
        }
    }
}
