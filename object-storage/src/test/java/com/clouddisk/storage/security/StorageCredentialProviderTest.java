package com.clouddisk.storage.security;

import com.clouddisk.common.sigv4.SecretCipher;
import com.clouddisk.common.sigv4.SigV4Credentials;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("StorageCredentialProvider — AK → SK 与归属用户")
class StorageCredentialProviderTest {

    private JdbcTemplate jdbcTemplate;
    private SecretCipher cipher;
    private StorageCredentialProvider provider;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        cipher = new SecretCipher("unit-test-master-secret");
        provider = new StorageCredentialProvider(jdbcTemplate, cipher);
    }

    @Test
    @DisplayName("查到 ACTIVE 的 AK：解密出 SK 与 user_id")
    void shouldResolveAndDecrypt() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of(
                        "user_id", 7L,
                        "secret_cipher", cipher.encrypt("plain-secret"))));

        Optional<SigV4Credentials> credentials = provider.find("AK123");

        assertTrue(credentials.isPresent());
        assertEquals("plain-secret", credentials.get().secretKey());
        assertEquals(7L, credentials.get().userId());
    }

    @Test
    @DisplayName("查不到返回空")
    void shouldReturnEmpty() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of());

        assertTrue(provider.find("NOPE").isEmpty());
    }
}
