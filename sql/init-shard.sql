-- 分库初始化脚本：在主库上创建分片数据库
-- 此脚本在 init.sql 之后执行

CREATE DATABASE IF NOT EXISTS cloud_disk_0
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

CREATE DATABASE IF NOT EXISTS cloud_disk_1
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

-- 在每个分片库中创建 object_info 表
-- 分片键: bucket_id (MOD 2)

-- cloud_disk_0: 存放 bucket_id % 2 == 0 的对象
USE cloud_disk_0;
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

-- cloud_disk_1: 存放 bucket_id % 2 == 1 的对象
USE cloud_disk_1;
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

-- 回到主库
USE cloud_disk;
