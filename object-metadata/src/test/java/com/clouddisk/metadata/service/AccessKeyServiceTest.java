package com.clouddisk.metadata.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.clouddisk.common.exception.BaseException;
import com.clouddisk.common.sigv4.SecretCipher;
import com.clouddisk.common.sigv4.SigV4Credentials;
import com.clouddisk.metadata.dto.AccessKeyCreated;
import com.clouddisk.metadata.entity.AccessKeyInfo;
import com.clouddisk.metadata.mapper.AccessKeyMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("AccessKeyService — 签发 / 吊销 / 解析")
class AccessKeyServiceTest {

    private AccessKeyMapper mapper;
    private AccessKeyService service;
    private final SecretCipher cipher = new SecretCipher("unit-test-master-secret");

    @BeforeEach
    void setUp() {
        mapper = mock(AccessKeyMapper.class);
        service = new AccessKeyService(mapper, cipher);
    }

    @Test
    @DisplayName("签发：AK 20 位、SK 40 位，库里存的是密文且能还原")
    void shouldIssueAndStoreCipher() {
        AccessKeyCreated created = service.create(7L, "backup job");

        assertEquals(20, created.getAccessKey().length());
        assertEquals(40, created.getSecretKey().length());
        verify(mapper).insert(any(AccessKeyInfo.class));

        var captor = org.mockito.ArgumentCaptor.forClass(AccessKeyInfo.class);
        verify(mapper).insert(captor.capture());
        AccessKeyInfo saved = captor.getValue();
        assertEquals("ACTIVE", saved.getStatus());
        assertEquals(7L, saved.getUserId());
        assertNotEquals(created.getSecretKey(), saved.getSecretCipher());
        assertEquals(created.getSecretKey(), cipher.decrypt(saved.getSecretCipher()));
    }

    @Test
    @DisplayName("解析：ACTIVE 的 AK 能取出 SK 与归属用户")
    void shouldResolveActiveKey() {
        String secret = "some-secret";
        AccessKeyInfo info = new AccessKeyInfo();
        info.setAccessKey("AK123");
        info.setUserId(9L);
        info.setSecretCipher(cipher.encrypt(secret));
        when(mapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(info);

        Optional<SigV4Credentials> resolved = service.resolve("AK123");

        assertTrue(resolved.isPresent());
        assertEquals(secret, resolved.get().secretKey());
        assertEquals(9L, resolved.get().userId());
    }

    @Test
    @DisplayName("解析：查不到返回空，而不是抛异常")
    void shouldReturnEmptyForUnknownKey() {
        when(mapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);
        assertTrue(service.resolve("NOPE").isEmpty());
    }

    @Test
    @DisplayName("吊销：不是自己的 AK 抛 AccessDenied")
    void shouldRejectRevokingOthersKey() {
        AccessKeyInfo info = new AccessKeyInfo();
        info.setId(1L);
        info.setUserId(7L);
        info.setAccessKey("AK123");
        when(mapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(info);

        assertThrows(BaseException.class, () -> service.revoke(8L, "AK123"));
    }
}
