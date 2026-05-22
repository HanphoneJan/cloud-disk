package com.clouddisk.metadata.controller;

import com.clouddisk.common.dto.Result;
import com.clouddisk.metadata.dto.LoginRequest;
import com.clouddisk.metadata.dto.LoginResponse;
import com.clouddisk.metadata.entity.UserInfo;
import com.clouddisk.metadata.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public Result<LoginResponse> login(@RequestBody @Valid LoginRequest request) {
        LoginResponse response = authService.login(request);
        return Result.success(response);
    }

    @GetMapping("/me")
    public Result<Map<String, Object>> me(@RequestHeader(value = "X-User-Id", required = false) Long userId) {
        UserInfo user = authService.getCurrentUser(userId);
        Map<String, Object> data = Map.of(
                "id", user.getId(),
                "username", user.getUsername(),
                "totalSpace", user.getTotalSpace() != null ? user.getTotalSpace() : 0L,
                "usedSpace", user.getUsedSpace() != null ? user.getUsedSpace() : 0L);
        return Result.success(data);
    }

    @PostMapping("/logout")
    public Result<Void> logout(@RequestHeader(value = "Authorization", required = false) String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            authService.logout(authHeader.substring(7));
        }
        return Result.success();
    }
}
