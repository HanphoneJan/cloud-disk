package com.clouddisk.metadata.controller;

import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.exception.BaseException;
import com.clouddisk.common.exception.GlobalExceptionHandler;
import com.clouddisk.metadata.dto.LoginRequest;
import com.clouddisk.metadata.dto.LoginResponse;
import com.clouddisk.metadata.entity.UserInfo;
import com.clouddisk.metadata.service.AuthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("AuthController API 测试")
class AuthControllerTest {

    private MockMvc mockMvc;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = mock(AuthService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .defaultRequest(get("/").accept(MediaType.APPLICATION_JSON))
                .build();
    }

    // ── POST /login ──────────────────────────────────────────────

    @Nested
    @DisplayName("POST /login — 用户登录")
    class Login {

        @Test
        @DisplayName("正常登录返回 token、userId、username")
        void shouldReturnTokenOnValidCredentials() throws Exception {
            LoginRequest request = new LoginRequest();
            request.setUsername("admin");
            request.setPassword("password123");

            when(authService.login(any(LoginRequest.class)))
                    .thenReturn(new LoginResponse("jwt-token-xxx", 1L, "admin"));

            mockMvc.perform(post("/login")
                            .accept(MediaType.APPLICATION_JSON)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(new ObjectMapper().writeValueAsString(request)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.token").value("jwt-token-xxx"))
                    .andExpect(jsonPath("$.data.userId").value(1))
                    .andExpect(jsonPath("$.data.username").value("admin"));
        }

        @Test
        @DisplayName("用户名缺失时返回 400")
        void shouldReturn400WhenUsernameMissing() throws Exception {
            LoginRequest request = new LoginRequest();
            request.setPassword("password123");

            mockMvc.perform(post("/login")
                            .accept(MediaType.APPLICATION_JSON)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(new ObjectMapper().writeValueAsString(request)))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("密码缺失时返回 400")
        void shouldReturn400WhenPasswordMissing() throws Exception {
            LoginRequest request = new LoginRequest();
            request.setUsername("admin");

            mockMvc.perform(post("/login")
                            .accept(MediaType.APPLICATION_JSON)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(new ObjectMapper().writeValueAsString(request)))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("服务层抛 BaseException 时返回对应错误")
        void shouldReturnErrorWhenServiceThrowsBaseException() throws Exception {
            LoginRequest request = new LoginRequest();
            request.setUsername("admin");
            request.setPassword("wrong");

            when(authService.login(any(LoginRequest.class)))
                    .thenThrow(new BaseException(S3ErrorCode.ACCESS_DENIED, "用户名或密码错误"));

            mockMvc.perform(post("/login")
                            .accept(MediaType.APPLICATION_JSON)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(new ObjectMapper().writeValueAsString(request)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(403))
                    .andExpect(jsonPath("$.message").value("用户名或密码错误"));
        }
    }

    // ── GET /me ──────────────────────────────────────────────────

    @Nested
    @DisplayName("GET /me — 获取当前用户信息")
    class GetMe {

        @Test
        @DisplayName("正常返回用户信息及存储配额")
        void shouldReturnUserInfoWithQuota() throws Exception {
            UserInfo user = new UserInfo();
            user.setId(1L);
            user.setUsername("admin");
            user.setTotalSpace(1073741824L);
            user.setUsedSpace(536870912L);

            when(authService.getCurrentUser(anyLong())).thenReturn(user);

            mockMvc.perform(get("/me")
                            .accept(MediaType.APPLICATION_JSON)
                            .header("X-User-Id", "1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.id").value(1))
                    .andExpect(jsonPath("$.data.username").value("admin"))
                    .andExpect(jsonPath("$.data.totalSpace").value(1073741824))
                    .andExpect(jsonPath("$.data.usedSpace").value(536870912));
        }

        @Test
        @DisplayName("X-User-Id 为空时正常返回")
        void shouldReturnInfoWhenUserIdHeaderMissing() throws Exception {
            UserInfo user = new UserInfo();
            user.setId(1L);
            user.setUsername("admin");
            user.setTotalSpace(0L);
            user.setUsedSpace(0L);

            when(authService.getCurrentUser(null)).thenReturn(user);

            mockMvc.perform(get("/me")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.id").value(1));
        }

        @Test
        @DisplayName("totalSpace/usedSpace 为 null 时默认返回 0")
        void shouldDefaultNullQuotaToZero() throws Exception {
            UserInfo user = new UserInfo();
            user.setId(2L);
            user.setUsername("user2");
            user.setTotalSpace(null);
            user.setUsedSpace(null);

            when(authService.getCurrentUser(anyLong())).thenReturn(user);

            mockMvc.perform(get("/me")
                            .accept(MediaType.APPLICATION_JSON)
                            .header("X-User-Id", "2"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalSpace").value(0))
                    .andExpect(jsonPath("$.data.usedSpace").value(0));
        }
    }

    // ── POST /logout ─────────────────────────────────────────────

    @Nested
    @DisplayName("POST /logout — 用户登出")
    class Logout {

        @Test
        @DisplayName("正常登出返回成功")
        void shouldReturnSuccessOnLogout() throws Exception {
            doNothing().when(authService).logout(anyString());

            mockMvc.perform(post("/logout")
                            .accept(MediaType.APPLICATION_JSON)
                            .header("Authorization", "Bearer jwt-token-xxx"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }

        @Test
        @DisplayName("无 Authorization 头时不报错")
        void shouldNotFailWhenAuthHeaderMissing() throws Exception {
            mockMvc.perform(post("/logout")
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }
    }
}
