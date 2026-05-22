package com.clouddisk.metadata.service;

import com.clouddisk.metadata.dto.LoginRequest;
import com.clouddisk.metadata.dto.LoginResponse;
import com.clouddisk.metadata.entity.UserInfo;

import jakarta.validation.Valid;

public interface AuthService {

    LoginResponse login(@Valid LoginRequest request);

    UserInfo getCurrentUser(Long userId);

    /**
     * 登出：将 token 加入 Redis 黑名单
     */
    void logout(String token);
}
