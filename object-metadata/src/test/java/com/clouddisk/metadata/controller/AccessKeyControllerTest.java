package com.clouddisk.metadata.controller;

import com.clouddisk.common.exception.GlobalExceptionHandler;
import com.clouddisk.metadata.dto.AccessKeyCreated;
import com.clouddisk.metadata.entity.AccessKeyInfo;
import com.clouddisk.metadata.service.AccessKeyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("AccessKeyController — 机器客户端密钥的签发与吊销")
class AccessKeyControllerTest {

    private MockMvc mockMvc;
    private AccessKeyService service;

    @BeforeEach
    void setUp() {
        service = mock(AccessKeyService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new AccessKeyController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .defaultRequest(get("/").accept(MediaType.APPLICATION_JSON))
                .build();
    }

    @Test
    @DisplayName("列表只返回元信息，不包含 SK")
    void shouldNotLeakSecretInList() throws Exception {
        AccessKeyInfo info = new AccessKeyInfo();
        info.setAccessKey("AK123");
        info.setStatus("ACTIVE");
        info.setCreatedAt(LocalDateTime.of(2026, 12, 1, 10, 0));
        when(service.list(7L)).thenReturn(List.of(info));

        mockMvc.perform(get("/api/access-keys").header("X-User-Id", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].accessKey").value("AK123"))
                .andExpect(jsonPath("$.data[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.data[0].secretKey").doesNotExist())
                .andExpect(jsonPath("$.data[0].secretCipher").doesNotExist());
    }

    @Test
    @DisplayName("创建返回 201，SK 只在这一次出现")
    void shouldReturnSecretOnceOnCreate() throws Exception {
        when(service.create(7L, "backup")).thenReturn(AccessKeyCreated.builder()
                .accessKey("AK-NEW").secretKey("SK-NEW").description("backup").build());

        mockMvc.perform(post("/api/access-keys")
                        .header("X-User-Id", "7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"backup\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.accessKey").value("AK-NEW"))
                .andExpect(jsonPath("$.data.secretKey").value("SK-NEW"));
    }

    @Test
    @DisplayName("吊销按 AK 走，归属校验在 service 里")
    void shouldRevoke() throws Exception {
        doNothing().when(service).revoke(7L, "AK123");

        mockMvc.perform(delete("/api/access-keys/AK123").header("X-User-Id", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        verify(service).revoke(7L, "AK123");
    }

    @Test
    @DisplayName("没有用户身份时把 null 交给 service（由它拒绝）")
    void shouldPassNullIdentityToService() throws Exception {
        when(service.create(any(), any())).thenReturn(AccessKeyCreated.builder()
                .accessKey("AK").secretKey("SK").build());

        mockMvc.perform(post("/api/access-keys")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated());

        verify(service).create(eq(null), any());
    }
}
