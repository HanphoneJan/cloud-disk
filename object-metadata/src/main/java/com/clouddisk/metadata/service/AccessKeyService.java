package com.clouddisk.metadata.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.exception.BaseException;
import com.clouddisk.common.sigv4.SecretCipher;
import com.clouddisk.common.sigv4.SigV4Credentials;
import com.clouddisk.metadata.dto.AccessKeyCreated;
import com.clouddisk.metadata.entity.AccessKeyInfo;
import com.clouddisk.metadata.mapper.AccessKeyMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Access Key 的签发、吊销与解析。
 *
 * <p>AK 用来在请求里认人，SK 用来验签；SK 必须可还原（HMAC 要原文），
 * 所以落库是 AES-GCM 密文，不是 hash。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccessKeyService {

    private static final char[] AK_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();
    private static final char[] SK_ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    private static final int AK_LENGTH = 20;
    private static final int SK_LENGTH = 40;

    private final AccessKeyMapper accessKeyMapper;
    private final SecretCipher secretCipher;
    private final SecureRandom random = new SecureRandom();

    public List<AccessKeyInfo> list(Long userId) {
        return accessKeyMapper.selectList(new LambdaQueryWrapper<AccessKeyInfo>()
                .eq(AccessKeyInfo::getUserId, userId)
                .orderByDesc(AccessKeyInfo::getCreatedAt));
    }

    public AccessKeyCreated create(Long userId, String description) {
        if (userId == null) {
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "Missing user identity");
        }
        String accessKey = randomString(AK_ALPHABET, AK_LENGTH);
        String secretKey = randomString(SK_ALPHABET, SK_LENGTH);

        AccessKeyInfo info = new AccessKeyInfo();
        info.setUserId(userId);
        info.setAccessKey(accessKey);
        info.setSecretCipher(secretCipher.encrypt(secretKey));
        info.setStatus(AccessKeyInfo.Status.ACTIVE.name());
        info.setDescription(description);
        info.setCreatedAt(LocalDateTime.now());
        accessKeyMapper.insert(info);

        log.info("签发 Access Key: userId={}, accessKey={}", userId, accessKey);
        return AccessKeyCreated.builder()
                .accessKey(accessKey)
                .secretKey(secretKey)
                .description(description)
                .build();
    }

    public void revoke(Long userId, String accessKey) {
        AccessKeyInfo info = accessKeyMapper.selectOne(new LambdaQueryWrapper<AccessKeyInfo>()
                .eq(AccessKeyInfo::getAccessKey, accessKey));
        if (info == null) {
            return;
        }
        if (userId == null || !userId.equals(info.getUserId())) {
            throw new BaseException(S3ErrorCode.ACCESS_DENIED, "Access Denied.");
        }
        accessKeyMapper.update(null, new LambdaUpdateWrapper<AccessKeyInfo>()
                .eq(AccessKeyInfo::getId, info.getId())
                .set(AccessKeyInfo::getStatus, AccessKeyInfo.Status.REVOKED.name())
                .set(AccessKeyInfo::getRevokedAt, LocalDateTime.now()));
        log.info("吊销 Access Key: userId={}, accessKey={}", userId, accessKey);
    }

    /** 验签用：按 AK 找 SK 与归属用户。 */
    public Optional<SigV4Credentials> resolve(String accessKey) {
        AccessKeyInfo info = accessKeyMapper.selectOne(new LambdaQueryWrapper<AccessKeyInfo>()
                .eq(AccessKeyInfo::getAccessKey, accessKey)
                .eq(AccessKeyInfo::getStatus, AccessKeyInfo.Status.ACTIVE.name()));
        if (info == null) {
            return Optional.empty();
        }
        return Optional.of(new SigV4Credentials(
                info.getAccessKey(), secretCipher.decrypt(info.getSecretCipher()), info.getUserId()));
    }

    private String randomString(char[] alphabet, int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(alphabet[random.nextInt(alphabet.length)]);
        }
        return sb.toString();
    }
}
