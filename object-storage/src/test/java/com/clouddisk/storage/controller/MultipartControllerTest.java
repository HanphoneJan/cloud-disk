package com.clouddisk.storage.controller;

import com.clouddisk.common.exception.GlobalExceptionHandler;
import com.clouddisk.common.sigv4.S3RequestMarker;
import com.clouddisk.storage.dto.UploadInitResponse;
import com.clouddisk.storage.service.MultipartUploadService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * MultipartController API 测试。
 * 注意: {*objectKey} 路径变量会捕获前导 /，所以 objectKey 实际值为 "/large.bin" 而非 "large.bin"。
 */
@DisplayName("MultipartController API 测试")
class MultipartControllerTest {

    private MockMvc mockMvc;
    private MultipartUploadService multipartUploadService;

    @BeforeEach
    void setUp() {
        multipartUploadService = mock(MultipartUploadService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new MultipartController(multipartUploadService, new com.fasterxml.jackson.databind.ObjectMapper()))
                .setControllerAdvice(new GlobalExceptionHandler())
                .defaultRequest(get("/").accept(MediaType.APPLICATION_JSON))
                .build();
    }

    @Nested
    @DisplayName("POST /{bucket}/{*objectKey}?uploads — 初始化分片上传")
    class InitMultipartUpload {

        @Test
        @DisplayName("正常初始化返回 uploadId")
        void shouldReturnUploadId() throws Exception {
            when(multipartUploadService.createMultipartUpload("my-bucket", "/large.bin", null))
                    .thenReturn("upload-id-abc-123");

            mockMvc.perform(post("/{bucket}/{objectKey}", "my-bucket", "large.bin")
                            .accept(MediaType.APPLICATION_JSON)
                            .param("uploads", ""))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.uploadId").value("upload-id-abc-123"))
                    .andExpect(jsonPath("$.data.bucket").value("my-bucket"))
                    .andExpect(jsonPath("$.data.key").value("/large.bin"));
        }

        @Test
        @DisplayName("带 X-User-Id 初始化")
        void shouldInitWithUserId() throws Exception {
            when(multipartUploadService.createMultipartUpload("my-bucket", "/user-file.bin", 99L))
                    .thenReturn("upload-id-user-99");

            mockMvc.perform(post("/{bucket}/{objectKey}", "my-bucket", "user-file.bin")
                            .accept(MediaType.APPLICATION_JSON)
                            .param("uploads", "")
                            .header("X-User-Id", "99"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.uploadId").value("upload-id-user-99"));
        }

        @Test
        @DisplayName("嵌套路径初始化")
        void shouldInitForNestedPath() throws Exception {
            when(multipartUploadService.createMultipartUpload("my-bucket", "/dir/large.bin", null))
                    .thenReturn("nested-upload-id");

            mockMvc.perform(post("/{bucket}/{objectKey}", "my-bucket", "dir/large.bin")
                            .accept(MediaType.APPLICATION_JSON)
                            .param("uploads", ""))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.key").value("/dir/large.bin"));
        }
    }

    @Nested
    @DisplayName("PUT …?partNumber&uploadId — 上传分片")
    class UploadPart {

        @Test
        @DisplayName("正常上传分片返回 ETag 头")
        void shouldReturnEtagHeader() throws Exception {
            when(multipartUploadService.uploadPart(
                    eq("my-bucket"), eq("/large.bin"), eq("upload-1"), eq(1), any(), anyInt()))
                    .thenReturn("part1-etag-xyz");

            mockMvc.perform(put("/{bucket}/{objectKey}", "my-bucket", "large.bin")
                            .param("partNumber", "1")
                            .param("uploadId", "upload-1")
                            .content("part-1-content-data"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("ETag", "\"part1-etag-xyz\""));
        }

        @Test
        @DisplayName("上传第二个分片")
        void shouldUploadPart2() throws Exception {
            when(multipartUploadService.uploadPart(
                    eq("my-bucket"), eq("/large.bin"), eq("upload-1"), eq(2), any(), anyInt()))
                    .thenReturn("part2-etag");

            mockMvc.perform(put("/{bucket}/{objectKey}", "my-bucket", "large.bin")
                            .param("partNumber", "2")
                            .param("uploadId", "upload-1")
                            .content("part-2-data"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("ETag", "\"part2-etag\""));
        }
    }

    @Nested
    @DisplayName("POST …?uploadId — 完成分片上传")
    class CompleteMultipartUpload {

        @Test
        @DisplayName("正常完成返回对象 key 和 etag")
        void shouldCompleteSuccessfully() throws Exception {
            UploadInitResponse result = UploadInitResponse.builder()
                    .objectKey("/large.bin").etag("final-etag").instant(true).build();

            when(multipartUploadService.completeMultipartUpload(
                    eq("my-bucket"), eq("/large.bin"), eq("upload-1"), any()))
                    .thenReturn(result);

            String xmlBody = """
                    <CompleteMultipartUpload>
                        <Part><PartNumber>1</PartNumber><ETag>part1-etag</ETag></Part>
                        <Part><PartNumber>2</PartNumber><ETag>part2-etag</ETag></Part>
                    </CompleteMultipartUpload>""";

            mockMvc.perform(post("/{bucket}/{objectKey}", "my-bucket", "large.bin")
                            .accept(MediaType.APPLICATION_JSON)
                            .param("uploadId", "upload-1")
                            .contentType("application/xml")
                            .content(xmlBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.objectKey").value("/large.bin"))
                    .andExpect(jsonPath("$.data.etag").value("final-etag"));
        }
    }

    @Nested
    @DisplayName("DELETE …?uploadId — 取消分片上传")
    class AbortMultipartUpload {

        @Test
        @DisplayName("正常取消返回成功")
        void shouldAbortSuccessfully() throws Exception {
            doNothing().when(multipartUploadService)
                    .abortMultipartUpload("my-bucket", "/large.bin", "upload-1");

            mockMvc.perform(delete("/{bucket}/{objectKey}", "my-bucket", "large.bin")
                            .accept(MediaType.APPLICATION_JSON)
                            .param("uploadId", "upload-1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }

        @Test
        @DisplayName("取消嵌套路径的上传")
        void shouldAbortNestedPath() throws Exception {
            doNothing().when(multipartUploadService)
                    .abortMultipartUpload("my-bucket", "/dir/large.bin", "upload-nested");

            mockMvc.perform(delete("/{bucket}/{objectKey}", "my-bucket", "dir/large.bin")
                            .accept(MediaType.APPLICATION_JSON)
                            .param("uploadId", "upload-nested"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }
    }

    @Nested
    @DisplayName("GET …?uploadId — 列出已上传分片")
    class ListParts {

        @Test
        @DisplayName("正常返回分片列表")
        void shouldReturnPartsList() throws Exception {
            Map<String, Object> part = Map.of(
                    "partNumber", 1,
                    "etag", "part1-etag",
                    "size", 5242880,
                    "lastModified", "2026-05-15T10:00:00"
            );

            when(multipartUploadService.listParts("my-bucket", "/large.bin", "upload-1"))
                    .thenReturn(List.of(part));

            mockMvc.perform(get("/{bucket}/{objectKey}", "my-bucket", "large.bin")
                            .accept(MediaType.APPLICATION_JSON)
                            .param("uploadId", "upload-1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data[0].partNumber").value(1))
                    .andExpect(jsonPath("$.data[0].etag").value("part1-etag"))
                    .andExpect(jsonPath("$.data[0].size").value(5242880));
        }

        @Test
        @DisplayName("无分片时返回空数组")
        void shouldReturnEmptyList() throws Exception {
            when(multipartUploadService.listParts("my-bucket", "/large.bin", "upload-empty"))
                    .thenReturn(List.of());

            mockMvc.perform(get("/{bucket}/{objectKey}", "my-bucket", "large.bin")
                            .accept(MediaType.APPLICATION_JSON)
                            .param("uploadId", "upload-empty"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data").isArray())
                    .andExpect(jsonPath("$.data").isEmpty());
        }
    }

    @Nested
    @DisplayName("SigV4 请求的 ListParts")
    class ListPartsS3 {

        @Test
        @DisplayName("返回 ListPartsResult XML，Key 去掉前导斜杠")
        void shouldReturnXml() throws Exception {
            when(multipartUploadService.listParts("my-bucket", "/large.bin", "upload-1"))
                    .thenReturn(List.of(Map.of(
                            "PartNumber", 1,
                            "ETag", "etag-1",
                            "Size", 5242880L,
                            "LastModified", new java.util.Date(0))));

            mockMvc.perform(get("/{bucket}/{objectKey}", "my-bucket", "large.bin")
                            .param("uploadId", "upload-1")
                            .requestAttr(S3RequestMarker.ATTRIBUTE, Boolean.TRUE))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_XML))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "<Key>large.bin</Key>")))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "<PartNumber>1</PartNumber>")))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "<ETag>\"etag-1\"</ETag>")));
        }
    }

    @Nested
    @DisplayName("SigV4 请求的 Init / Complete")
    class MultipartS3Xml {

        @Test
        @DisplayName("Init 返回 InitiateMultipartUploadResult XML")
        void initReturnsXml() throws Exception {
            when(multipartUploadService.createMultipartUpload("my-bucket", "/big.bin", null))
                    .thenReturn("uid-1");

            mockMvc.perform(post("/{bucket}/{objectKey}", "my-bucket", "big.bin")
                            .param("uploads", "")
                            .requestAttr(S3RequestMarker.ATTRIBUTE, Boolean.TRUE))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_XML))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "<InitiateMultipartUploadResult")))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "<UploadId>uid-1</UploadId>")));
        }

        @Test
        @DisplayName("Complete 解析 octet-stream 的 XML body，返回 XML")
        void completeAcceptsOctetStreamXml() throws Exception {
            when(multipartUploadService.completeMultipartUpload(
                    eq("my-bucket"), eq("/big.bin"), eq("uid-1"), any()))
                    .thenReturn(UploadInitResponse.uploaded("/big.bin", "etag-9"));

            String body = "<CompleteMultipartUpload>"
                    + "<Part><PartNumber>1</PartNumber><ETag>etag-9</ETag></Part>"
                    + "</CompleteMultipartUpload>";

            mockMvc.perform(post("/{bucket}/{objectKey}", "my-bucket", "big.bin")
                            .param("uploadId", "uid-1")
                            .requestAttr(S3RequestMarker.ATTRIBUTE, Boolean.TRUE)
                            .contentType(MediaType.APPLICATION_OCTET_STREAM)
                            .content(body))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_XML))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "<CompleteMultipartUploadResult")))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "<ETag>\"etag-9\"</ETag>")));
        }
    }
}
