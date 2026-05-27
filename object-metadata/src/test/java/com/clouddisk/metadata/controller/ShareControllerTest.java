package com.clouddisk.metadata.controller;

import com.clouddisk.common.exception.GlobalExceptionHandler;
import com.clouddisk.metadata.dto.ShareCreateRequest;
import com.clouddisk.metadata.entity.ShareLink;
import com.clouddisk.metadata.service.ShareService;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("ShareController API 测试")
class ShareControllerTest {

    private MockMvc mockMvc;
    private ShareService shareService;

    @BeforeEach
    void setUp() {
        shareService = mock(ShareService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new ShareController(shareService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .defaultRequest(get("/").accept(MediaType.APPLICATION_JSON))
                .build();
    }

    // ── POST /admin/share ────────────────────────────────────────

    @Nested
    @DisplayName("POST /admin/share — 创建分享链接")
    class CreateShare {

        @Test
        @DisplayName("正常创建返回 token、过期时间和最大下载次数")
        void shouldCreateShareSuccessfully() throws Exception {
            ShareCreateRequest request = new ShareCreateRequest();
            request.setBucketName("my-bucket");
            request.setObjectKeys(List.of("file1.txt", "file2.txt"));
            request.setPassword("share-pwd");
            request.setExpireMinutes(60L);
            request.setMaxDownloads(10);

            ShareLink link = new ShareLink();
            link.setToken("share-token-abc123");
            link.setExpireAt(LocalDateTime.of(2026, 5, 16, 10, 0));
            link.setMaxDownloads(10);

            when(shareService.createShareLink(any(ShareCreateRequest.class), any()))
                    .thenReturn(link);

            mockMvc.perform(post("/admin/share")
                            .accept(MediaType.APPLICATION_JSON)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(new ObjectMapper().writeValueAsString(request)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.token").value("share-token-abc123"))
                    .andExpect(jsonPath("$.data.expireAt").exists())
                    .andExpect(jsonPath("$.data.maxDownloads").value(10));
        }

        @Test
        @DisplayName("无需密码即可创建分享")
        void shouldCreateShareWithoutPassword() throws Exception {
            ShareCreateRequest request = new ShareCreateRequest();
            request.setBucketName("my-bucket");
            request.setObjectKeys(List.of("public.txt"));

            ShareLink link = new ShareLink();
            link.setToken("token-public");
            link.setExpireAt(LocalDateTime.of(2026, 6, 15, 10, 0));
            link.setMaxDownloads(100);

            when(shareService.createShareLink(any(ShareCreateRequest.class), any()))
                    .thenReturn(link);

            mockMvc.perform(post("/admin/share")
                            .accept(MediaType.APPLICATION_JSON)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(new ObjectMapper().writeValueAsString(request)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.token").value("token-public"));
        }
    }

    // ── GET /admin/shares ────────────────────────────────────────

    @Nested
    @DisplayName("GET /admin/shares — 我的分享列表")
    class ListShares {

        @Test
        @DisplayName("正常返回分享列表，含状态、下载次数")
        void shouldReturnShareList() throws Exception {
            ShareLink link = new ShareLink();
            link.setId(1L);
            link.setToken("token-1");
            link.setObjectKeys("[\"file1.txt\"]");
            link.setStatus(ShareLink.Status.ACTIVE);
            link.setExpireAt(LocalDateTime.of(2026, 6, 15, 10, 0));
            link.setCurrentDownloads(3);
            link.setMaxDownloads(50);
            link.setCreatedAt(LocalDateTime.of(2026, 5, 15, 10, 0));

            Page<ShareLink> page = new Page<>(1, 20);
            page.setRecords(List.of(link));
            page.setTotal(1);
            when(shareService.listMyShares(any(), anyInt(), anyInt())).thenReturn(page);

            mockMvc.perform(get("/admin/shares")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.list[0].id").value(1))
                    .andExpect(jsonPath("$.data.list[0].token").value("token-1"))
                    .andExpect(jsonPath("$.data.list[0].status").value("ACTIVE"))
                    .andExpect(jsonPath("$.data.list[0].currentDownloads").value(3))
                    .andExpect(jsonPath("$.data.list[0].maxDownloads").value(50))
                    .andExpect(jsonPath("$.data.list[0].createdAt").exists());
        }

        @Test
        @DisplayName("显示 REVOKED 和 EXPIRED 状态")
        void shouldShowAllStatuses() throws Exception {
            ShareLink revoked = new ShareLink();
            revoked.setId(1L);
            revoked.setToken("t1");
            revoked.setObjectKeys("[\"a.txt\"]");
            revoked.setStatus(ShareLink.Status.REVOKED);
            revoked.setCreatedAt(LocalDateTime.now());

            ShareLink expired = new ShareLink();
            expired.setId(2L);
            expired.setToken("t2");
            expired.setObjectKeys("[\"b.txt\"]");
            expired.setStatus(ShareLink.Status.EXPIRED);
            expired.setCreatedAt(LocalDateTime.now());

            Page<ShareLink> page = new Page<>(1, 20);
            page.setRecords(List.of(revoked, expired));
            page.setTotal(2);
            when(shareService.listMyShares(any(), anyInt(), anyInt())).thenReturn(page);

            mockMvc.perform(get("/admin/shares")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.list[0].status").value("REVOKED"))
                    .andExpect(jsonPath("$.data.list[1].status").value("EXPIRED"));
        }
    }

    // ── POST /admin/share/{id}/revoke ────────────────────────────

    @Nested
    @DisplayName("POST /admin/share/{id}/revoke — 撤销分享")
    class RevokeShare {

        @Test
        @DisplayName("正常撤销返回成功")
        void shouldRevokeSuccessfully() throws Exception {
            doNothing().when(shareService).revokeShare(eq(1L), any());

            mockMvc.perform(post("/admin/share/{id}/revoke", 1)
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }

        @Test
        @DisplayName("可携带 X-User-Id 撤销")
        void shouldRevokeWithUserId() throws Exception {
            doNothing().when(shareService).revokeShare(eq(2L), eq(42L));

            mockMvc.perform(post("/admin/share/{id}/revoke", 2)
                            .accept(MediaType.APPLICATION_JSON)
                            .header("X-User-Id", "42"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }
    }

    // ── GET /share/{token}/files ─────────────────────────────────

    @Nested
    @DisplayName("GET /share/{token}/files — 公开分享文件列表")
    class GetShareFiles {

        @Test
        @DisplayName("正常返回分享文件列表")
        void shouldReturnSharedFiles() throws Exception {
            Map<String, Object> file = Map.of(
                    "objectKey", "shared-file.txt",
                    "size", 2048L,
                    "contentType", "text/plain",
                    "etag", "abc123"
            );
            when(shareService.getShareFiles("valid-token")).thenReturn(List.of(file));

            mockMvc.perform(get("/share/{token}/files", "valid-token")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data[0].objectKey").value("shared-file.txt"))
                    .andExpect(jsonPath("$.data[0].size").value(2048))
                    .andExpect(jsonPath("$.data[0].contentType").value("text/plain"))
                    .andExpect(jsonPath("$.data[0].etag").value("abc123"));
        }
    }
}
