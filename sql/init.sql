-- cloud-disk 数据库初始化脚本
CREATE DATABASE IF NOT EXISTS cloud_disk
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE cloud_disk;

-- 用户信息表
CREATE TABLE IF NOT EXISTS user_info (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    password VARCHAR(255) NOT NULL COMMENT 'bcrypt 加密',
    total_space BIGINT NOT NULL DEFAULT 10737418240 COMMENT '总空间 10GB',
    used_space BIGINT NOT NULL DEFAULT 0 COMMENT '已用空间',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB;

-- Bucket 信息表
CREATE TABLE IF NOT EXISTS bucket_info (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    bucket_name VARCHAR(255) NOT NULL UNIQUE,
    region VARCHAR(64) NOT NULL DEFAULT 'us-east-1',
    storage_type ENUM('MINIO', 'LOCAL', 'OSS') NOT NULL DEFAULT 'MINIO',
    owner_user_id BIGINT NOT NULL,
    status ENUM('ACTIVE', 'DELETED') NOT NULL DEFAULT 'ACTIVE',
    quota_bytes BIGINT NOT NULL DEFAULT 0 COMMENT '配额字节数，0 表示不限制',
    used_bytes BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_owner (owner_user_id)
) ENGINE=InnoDB;

-- 对象信息表
CREATE TABLE IF NOT EXISTS object_info (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    bucket_id BIGINT NOT NULL,
    object_key VARCHAR(255) NOT NULL,
    etag VARCHAR(64) NOT NULL DEFAULT '',
    size BIGINT NOT NULL DEFAULT 0 COMMENT '文件大小（字节）',
    content_type VARCHAR(255) NOT NULL DEFAULT 'application/octet-stream',
    md5_hash VARCHAR(64) NOT NULL DEFAULT '',
    upload_user_id BIGINT NOT NULL DEFAULT 0,
    status ENUM('NORMAL', 'RECYCLED', 'DELETED') NOT NULL DEFAULT 'NORMAL',
    user_metadata JSON,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_bucket_object (bucket_id, object_key),
    INDEX idx_status (status),
    INDEX idx_bucket_id (bucket_id)
) ENGINE=InnoDB;

-- 分片上传表
CREATE TABLE IF NOT EXISTS multipart_upload (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    upload_id VARCHAR(64) NOT NULL UNIQUE,
    bucket_id BIGINT NOT NULL,
    object_key VARCHAR(255) NOT NULL,
    initiated_by BIGINT NOT NULL DEFAULT 0,
    initiated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at DATETIME NOT NULL,
    status ENUM('IN_PROGRESS', 'COMPLETED', 'ABORTED') NOT NULL DEFAULT 'IN_PROGRESS',
    INDEX idx_bucket_object (bucket_id, object_key)
) ENGINE=InnoDB;

-- 本地消息表（outbox 模式）
CREATE TABLE IF NOT EXISTS outbox_table (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    message_type VARCHAR(64) NOT NULL COMMENT '消息类型，如 OBJECT_CREATED',
    payload JSON NOT NULL COMMENT '消息载荷',
    status ENUM('PENDING', 'SUCCESS', 'FAILED') NOT NULL DEFAULT 'PENDING',
    retry_count INT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    next_retry_at DATETIME NULL,
    INDEX idx_status_created (status, created_at)
) ENGINE=InnoDB;

-- 分享链接表
CREATE TABLE IF NOT EXISTS share_link (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    token VARCHAR(32) NOT NULL UNIQUE COMMENT '短码',
    bucket_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL COMMENT '分享创建者（bucket 所有者）',
    object_keys JSON NOT NULL COMMENT '分享的对象键列表',
    password VARCHAR(255) COMMENT 'bcrypt 加密，可空表示公开分享',
    expire_at DATETIME NOT NULL,
    max_downloads INT NOT NULL DEFAULT 0 COMMENT '0 表示不限次数',
    current_downloads INT NOT NULL DEFAULT 0,
    status ENUM('ACTIVE', 'EXPIRED', 'REVOKED') NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_token (token),
    INDEX idx_status (status),
    INDEX idx_user_id (user_id)
) ENGINE=InnoDB;

-- 插入测试用户 (密码: 123456, bcrypt)
INSERT INTO user_info (username, password) VALUES
    ('admin', '$2b$12$z96q0PunEOBsV9TIbbN49u6jkYvk.ELLQnoGVksHkSGjqPCafx3ry')
ON DUPLICATE KEY UPDATE username = username;
