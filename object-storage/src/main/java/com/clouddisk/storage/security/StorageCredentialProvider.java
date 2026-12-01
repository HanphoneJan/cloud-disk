package com.clouddisk.storage.security;

import com.clouddisk.common.sigv4.SecretCipher;
import com.clouddisk.common.sigv4.SigV4CredentialProvider;
import com.clouddisk.common.sigv4.SigV4Credentials;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * object-storage 侧的 AK 查询。直接读库（和 {@code bucket_info} 走同一条连接），
 * 不做服务调用；命中频率由 {@code SigV4AuthFilter} 的进程内缓存挡住。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StorageCredentialProvider implements SigV4CredentialProvider {

    private final JdbcTemplate jdbcTemplate;
    private final SecretCipher secretCipher;

    @Override
    public Optional<SigV4Credentials> find(String accessKey) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT user_id, secret_cipher FROM access_key "
                        + "WHERE access_key = ? AND status = 'ACTIVE'",
                accessKey);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> row = rows.get(0);
        Long userId = ((Number) row.get("user_id")).longValue();
        String secret = secretCipher.decrypt((String) row.get("secret_cipher"));
        return Optional.of(new SigV4Credentials(accessKey, secret, userId));
    }
}
