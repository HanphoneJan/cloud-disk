package com.clouddisk.metadata.controller;

import com.clouddisk.common.exception.GlobalExceptionHandler;
import com.clouddisk.metadata.entity.ObjectInfo;
import com.clouddisk.metadata.service.RecycleService;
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

@DisplayName("RecycleController API 测试")
class RecycleControllerTest {

    private MockMvc mockMvc;
    private RecycleService recycleService;

    @BeforeEach
    void setUp() {
        recycleService = mock(RecycleService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new RecycleController(recycleService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .defaultRequest(get("/").accept(MediaType.APPLICATION_JSON))
                .build();
    }

    // ── GET /admin/recycle ───────────────────────────────────────

    @Nested
    @DisplayName("GET /admin/recycle — 列出回收站项目")
    class ListRecycled {

        @Test
        @DisplayName("正常返回回收站列表")
        void shouldReturnRecycleItems() throws Exception {
            ObjectInfo obj = new ObjectInfo();
            obj.setId(1L);
            obj.setObjectKey("deleted-file.txt");
            obj.setSize(1024L);
            obj.setUpdatedAt(LocalDateTime.of(2026, 5, 15, 10, 0));

            Page<ObjectInfo> page = new Page<>(1, 20);
            page.setRecords(List.of(obj));
            page.setTotal(1);
            when(recycleService.listRecycled(isNull(), isNull(), anyInt(), anyInt())).thenReturn(page);

            mockMvc.perform(get("/admin/recycle")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.list[0].id").value(1))
                    .andExpect(jsonPath("$.data.list[0].objectKey").value("deleted-file.txt"))
                    .andExpect(jsonPath("$.data.list[0].size").value(1024));
        }

        @Test
        @DisplayName("可按 bucketId 过滤")
        void shouldFilterByBucketId() throws Exception {
            Page<ObjectInfo> page = new Page<>(1, 20);
            page.setRecords(List.of());
            page.setTotal(0);
            when(recycleService.listRecycled(eq(5L), isNull(), anyInt(), anyInt())).thenReturn(page);

            mockMvc.perform(get("/admin/recycle")
                            .accept(MediaType.APPLICATION_JSON)
                            .param("bucketId", "5"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.list").isArray())
                    .andExpect(jsonPath("$.data.list").isEmpty());
        }
    }

    // ── POST /admin/recycle/{id}/restore ─────────────────────────

    @Nested
    @DisplayName("POST /admin/recycle/{id}/restore — 恢复")
    class Restore {

        @Test
        @DisplayName("正常恢复返回成功")
        void shouldRestoreSuccessfully() throws Exception {
            doNothing().when(recycleService).restoreObject(eq(1L), anyLong(), eq(100L));

            mockMvc.perform(post("/admin/recycle/{objectId}/restore?bucketId=1", 1)
                            .accept(MediaType.APPLICATION_JSON)
                            .header("X-User-Id", "100"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }
    }

    // ── DELETE /admin/recycle/{id} ────────────────────────────────

    @Nested
    @DisplayName("DELETE /admin/recycle/{id} — 永久删除")
    class PermanentDelete {

        @Test
        @DisplayName("永久删除返回成功")
        void shouldPermanentDeleteSuccessfully() throws Exception {
            doNothing().when(recycleService).permanentDelete(eq(1L), anyLong(), any());

            mockMvc.perform(delete("/admin/recycle/{objectId}?bucketId=1", 1)
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }

        @Test
        @DisplayName("携带 X-User-Id 删除")
        void shouldDeleteWithUserId() throws Exception {
            doNothing().when(recycleService).permanentDelete(eq(2L), anyLong(), eq(100L));

            mockMvc.perform(delete("/admin/recycle/{objectId}?bucketId=1", 2)
                            .accept(MediaType.APPLICATION_JSON)
                            .header("X-User-Id", "100"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }
    }

    // ── DELETE /admin/recycle ────────────────────────────────────

    @Nested
    @DisplayName("DELETE /admin/recycle — 清空回收站")
    class EmptyRecycle {

        @Test
        @DisplayName("清空回收站返回成功")
        void shouldEmptyRecycleSuccessfully() throws Exception {
            doNothing().when(recycleService).emptyRecycleBin(any());

            mockMvc.perform(delete("/admin/recycle")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }

        @Test
        @DisplayName("携带 X-User-Id 清空")
        void shouldEmptyRecycleWithUserId() throws Exception {
            doNothing().when(recycleService).emptyRecycleBin(eq(42L));

            mockMvc.perform(delete("/admin/recycle")
                            .accept(MediaType.APPLICATION_JSON)
                            .header("X-User-Id", "42"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }
    }
}
