package com.clouddisk.metadata.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.clouddisk.common.constant.RedisKeyConstants;
import com.clouddisk.common.exception.BaseException;
import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.metadata.dto.LoginRequest;
import com.clouddisk.metadata.dto.LoginResponse;
import com.clouddisk.metadata.entity.UserInfo;
import com.clouddisk.metadata.mapper.UserInfoMapper;
import com.clouddisk.metadata.service.AuthService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.WeakKeyException;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@Validated
public class AuthServiceImpl implements AuthService {

    private final UserInfoMapper userInfoMapper;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final SecretKey signingKey;
    private final RedissonClient redissonClient;

    public AuthServiceImpl(UserInfoMapper userInfoMapper,
            @Value("${jwt.secret}") String secret,
            RedissonClient redissonClient) {
        this.userInfoMapper = userInfoMapper;
        this.redissonClient = redissonClient;

        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new WeakKeyException("JWT secret key must be at least 256 bits (32 bytes) for HS256, got " + keyBytes.length + " bytes");
        }
        this.signingKey = new SecretKeySpec(keyBytes, "HmacSHA256");
    }

    @Override
    public LoginResponse login(@Valid LoginRequest request) {
        UserInfo user = userInfoMapper.selectOne(
                new LambdaQueryWrapper<UserInfo>()
                        .eq(UserInfo::getUsername, request.getUsername()));

        if (user == null || !passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "用户名或密码错误");
        }

        Date issuedAt = new Date();
        Date expiration = new Date(System.currentTimeMillis() + 7 * 24 * 60 * 60 * 1000L); // 7天

        String token = Jwts.builder()
                .subject(user.getId().toString())
                .issuedAt(issuedAt)
                .expiration(expiration)
                .signWith(signingKey)
                .compact();

        log.info("用户登录成功: username={}, userId={}", user.getUsername(), user.getId());
        return new LoginResponse(token, user.getId(), user.getUsername());
    }

    @Override
    public void logout(String token) {
        // 解析 token 获取剩余有效期
        long remainingMillis;
        try {
            var claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            Date expiration = claims.getExpiration();
            remainingMillis = expiration.getTime() - System.currentTimeMillis();
        } catch (Exception e) {
            // token 无效或已过期，仍然写入黑名单（防止重放）
            remainingMillis = Duration.ofDays(7).toMillis();
        }

        if (remainingMillis <= 0) {
            return; // token 已过期，无需加入黑名单
        }

        RBucket<String> bucket = redissonClient.getBucket(
                RedisKeyConstants.KEY_JWT_BLACKLIST + token);
        bucket.set("1", remainingMillis, TimeUnit.MILLISECONDS);

        log.info("JWT 已加入黑名单: remainingMinutes={}", remainingMillis / 60000);
    }

    @Override
    public UserInfo getCurrentUser(Long userId) {
        if (userId == null) {
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "未登录");
        }
        UserInfo user = userInfoMapper.selectById(userId);
        if (user == null) {
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "用户不存在");
        }
        return user;
    }
}
