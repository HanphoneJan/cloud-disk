package com.clouddisk.metadata.controller;

import com.clouddisk.common.exception.GlobalExceptionHandler;
import com.clouddisk.metadata.entity.BucketInfo;
import com.clouddisk.metadata.entity.ObjectInfo;
import com.clouddisk.metadata.mapper.ObjectInfoMapper;
import com.clouddisk.metadata.security.BucketOwnershipGuard;
import com.clouddisk.metadata.service.BucketService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("BucketController API 测试")
class BucketControllerTest {

    private MockMvc mockMvc;
    private BucketService bucketService;
    private ObjectInfoMapper objectInfoMapper;
    private BucketOwnershipGuard ownershipGuard;

    @BeforeEach
    void setUp() {
        bucketService = mock(BucketService.class);
        objectInfoMapper = mock(ObjectInfoMapper.class);
        ownershipGuard = new BucketOwnershipGuard(bucketService);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new BucketController(bucketService, objectInfoMapper, ownershipGuard))
                .setControllerAdvice(new GlobalExceptionHandler())
                .defaultRequest(get("/").accept(MediaType.APPLICATION_JSON))
                .build();
    }

    // ── PUT /{bucket} ────────────────────────────────────────────

    @Nested
    @DisplayName("PUT /{bucket} — 创建存储桶")
    class CreateBucket {

        @Test
        @DisplayName("正常创建返回 201")
        void shouldReturn201OnCreate() throws Exception {
            when(bucketService.createBucket(eq("my-bucket"), isNull(), isNull(), isNull()))
                    .thenReturn(new BucketInfo());

            mockMvc.perform(put("/{bucket}", "my-bucket")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.code").value(200));
        }

        @Test
        @DisplayName("创建时可指定存储类型")
        void shouldCreateWithStorageType() throws Exception {
            when(bucketService.createBucket(eq("oss-bucket"), isNull(), eq("OSS"), eq(1L)))
                    .thenReturn(new BucketInfo());

            mockMvc.perform(put("/{bucket}", "oss-bucket")
                            .accept(MediaType.APPLICATION_JSON)
                            .header("X-User-Id", "1")
                            .header("X-Cloud-Storage-Type", "OSS"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.code").value(200));
        }
    }

    // ── GET / ────────────────────────────────────────────────────

    @Nested
    @DisplayName("GET / — 列出所有存储桶")
    class ListBuckets {

        @Test
        @DisplayName("正常返回桶列表")
        void shouldReturnBucketList() throws Exception {
            BucketInfo bucket = new BucketInfo();
            bucket.setBucketName("my-bucket");
            bucket.setCreatedAt(LocalDateTime.of(2026, 5, 15, 10, 0));

            Page<BucketInfo> page = new Page<>(1, 20);
            page.setRecords(List.of(bucket));
            page.setTotal(1);
            when(bucketService.listBuckets(isNull(), anyInt(), anyInt())).thenReturn(page);

            mockMvc.perform(get("/")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.list[0].Name").value("my-bucket"))
                    .andExpect(jsonPath("$.data.list[0].CreationDate").exists());
        }

        @Test
        @DisplayName("空桶列表返回空分页")
        void shouldReturnEmptyList() throws Exception {
            Page<BucketInfo> page = new Page<>(1, 20);
            page.setRecords(List.of());
            page.setTotal(0);
            when(bucketService.listBuckets(isNull(), anyInt(), anyInt())).thenReturn(page);

            mockMvc.perform(get("/")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.list").isArray())
                    .andExpect(jsonPath("$.data.list").isEmpty())
                    .andExpect(jsonPath("$.data.total").value(0));
        }
    }

    // ── DELETE /{bucket} ─────────────────────────────────────────

    @Nested
    @DisplayName("DELETE /{bucket} — 删除存储桶")
    class DeleteBucket {

        @Test
        @DisplayName("正常删除返回成功")
        void shouldDeleteSuccessfully() throws Exception {
            when(bucketService.headBucket("my-bucket")).thenReturn(ownedBucket(1L));
            doNothing().when(bucketService).deleteBucket("my-bucket");

            mockMvc.perform(delete("/{bucket}", "my-bucket")
                            .header("X-User-Id", "1")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }

        @Test
        @DisplayName("非归属人删除返回 403")
        void shouldRejectNonOwner() throws Exception {
            when(bucketService.headBucket("my-bucket")).thenReturn(ownedBucket(1L));

            mockMvc.perform(delete("/{bucket}", "my-bucket")
                            .header("X-User-Id", "2")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("AccessDenied"));
        }

        @Test
        @DisplayName("缺少用户身份返回 403")
        void shouldRejectMissingIdentity() throws Exception {
            when(bucketService.headBucket("my-bucket")).thenReturn(ownedBucket(1L));

            mockMvc.perform(delete("/{bucket}", "my-bucket")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isForbidden());
        }
    }

    private static BucketInfo ownedBucket(Long ownerUserId) {
        BucketInfo bucket = new BucketInfo();
        bucket.setId(1L);
        bucket.setBucketName("my-bucket");
        bucket.setOwnerUserId(ownerUserId);
        return bucket;
    }

    // ── GET /admin/objects JSON ──────────────────────────────────

    @Nested
    @DisplayName("GET /admin/objects — JSON 格式文件列表（Admin UI）")
    class ListObjectsJson {

        @Test
        @DisplayName("正常返回文件列表包含文件与文件夹")
        void shouldReturnFilesAndFolders() throws Exception {
            when(bucketService.headBucket("my-bucket")).thenReturn(ownedBucket(1L));

            ObjectInfo obj = new ObjectInfo();
            obj.setId(100L);
            obj.setObjectKey("file.txt");
            obj.setSize(1024L);
            obj.setEtag("abc");
            obj.setContentType("text/plain");
            obj.setUpdatedAt(LocalDateTime.of(2026, 5, 15, 10, 0));

            com.baomidou.mybatisplus.extension.plugins.pagination.Page<ObjectInfo> page =
                    new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1, 1001);
            page.setRecords(List.of(obj));
            page.setTotal(1);
            when(objectInfoMapper.selectPage(any(), any())).thenReturn(page);

            mockMvc.perform(get("/admin/objects")
                            .header("X-User-Id", "1")
                            .accept(MediaType.APPLICATION_JSON)
                            .param("bucketName", "my-bucket")
                            .param("prefix", "docs/")
                            .param("delimiter", "/")
                            .param("maxKeys", "100"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.files").isArray())
                    .andExpect(jsonPath("$.data.folders").isArray())
                    .andExpect(jsonPath("$.data.isTruncated").isBoolean());
        }

        @Test
        @DisplayName("缺 bucketName 参数时返回 400")
        void shouldReturn400WhenBucketNameMissing() throws Exception {
            mockMvc.perform(get("/admin/objects")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("有 continuationToken 时返回分页结果")
        void shouldRespectContinuationToken() throws Exception {
            when(bucketService.headBucket("my-bucket")).thenReturn(ownedBucket(1L));

            com.baomidou.mybatisplus.extension.plugins.pagination.Page<ObjectInfo> page =
                    new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1, 1001);
            page.setRecords(List.of());
            page.setTotal(0);
            when(objectInfoMapper.selectPage(any(), any())).thenReturn(page);

            mockMvc.perform(get("/admin/objects")
                            .header("X-User-Id", "1")
                            .accept(MediaType.APPLICATION_JSON)
                            .param("bucketName", "my-bucket")
                            .param("continuationToken", "last-key.txt"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }
    }
}
