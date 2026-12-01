package com.clouddisk.common.sigv4;

import java.util.Map;
import java.util.Optional;

/**
 * 按 Access Key 查 SK 与归属用户。两个服务各自实现：storage 用 JdbcTemplate，
 * metadata 用 MyBatis；查库频率由 {@link SigV4AuthFilter} 的进程内缓存挡住。
 */
public interface SigV4CredentialProvider {

    Optional<SigV4Credentials> find(String accessKey);
}
