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

-- Access Key（机器客户端 SigV4 用）
CREATE TABLE IF NOT EXISTS access_key (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    access_key VARCHAR(64) NOT NULL UNIQUE,
    secret_cipher VARCHAR(512) NOT NULL COMMENT 'AES-GCM 加密后的 SK，验签时要还原原文',
    status ENUM('ACTIVE', 'REVOKED') NOT NULL DEFAULT 'ACTIVE',
    description VARCHAR(128),
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revoked_at DATETIME NULL,
    INDEX idx_access_key_user (user_id)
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

-- ==========================================
-- XXL-Job 调度中心表（2.4.x）
-- ==========================================

CREATE TABLE IF NOT EXISTS xxl_job_group (
    id INT AUTO_INCREMENT PRIMARY KEY,
    app_name VARCHAR(64) NOT NULL COMMENT '执行器AppName',
    title VARCHAR(12) NOT NULL COMMENT '执行器名称',
    address_type TINYINT NOT NULL DEFAULT 0 COMMENT '0=自动注册, 1=手动录入',
    address_list TEXT COMMENT '执行器地址列表（多地址逗号分隔）',
    update_time DATETIME
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS xxl_job_info (
    id INT AUTO_INCREMENT PRIMARY KEY,
    job_group INT NOT NULL COMMENT '执行器主键ID',
    job_desc VARCHAR(255) NOT NULL,
    add_time DATETIME,
    update_time DATETIME,
    author VARCHAR(64),
    alarm_email VARCHAR(255),
    schedule_type VARCHAR(50) NOT NULL DEFAULT 'NONE',
    schedule_conf VARCHAR(128),
    misfire_strategy VARCHAR(50) NOT NULL DEFAULT 'DO_NOTHING',
    executor_route_strategy VARCHAR(50),
    executor_handler VARCHAR(255),
    executor_param VARCHAR(512),
    executor_block_strategy VARCHAR(50),
    executor_timeout INT NOT NULL DEFAULT 0,
    executor_fail_retry_count INT NOT NULL DEFAULT 0,
    glue_type VARCHAR(50) NOT NULL,
    glue_source MEDIUMTEXT,
    glue_remark VARCHAR(128),
    glue_updatetime DATETIME,
    child_jobid VARCHAR(255),
    trigger_status TINYINT NOT NULL DEFAULT 0 COMMENT '0=停止, 1=运行',
    trigger_last_time BIGINT NOT NULL DEFAULT 0,
    trigger_next_time BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS xxl_job_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    job_group INT NOT NULL,
    job_id INT NOT NULL,
    executor_address VARCHAR(255),
    executor_handler VARCHAR(255),
    executor_param VARCHAR(512),
    executor_sharding_param VARCHAR(20),
    executor_fail_retry_count INT NOT NULL DEFAULT 0,
    trigger_time DATETIME,
    trigger_code INT NOT NULL,
    trigger_msg TEXT,
    handle_time DATETIME,
    handle_code INT NOT NULL,
    handle_msg TEXT,
    alarm_status TINYINT NOT NULL DEFAULT 0,
    INDEX idx_trigger_time (trigger_time),
    INDEX idx_handle_code (handle_code)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS xxl_job_log_report (
    id INT AUTO_INCREMENT PRIMARY KEY,
    trigger_day DATETIME,
    running_count INT NOT NULL DEFAULT 0,
    suc_count INT NOT NULL DEFAULT 0,
    fail_count INT NOT NULL DEFAULT 0,
    UNIQUE KEY i_trigger_day (trigger_day)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS xxl_job_logglue (
    id INT AUTO_INCREMENT PRIMARY KEY,
    job_id INT NOT NULL,
    glue_type VARCHAR(50),
    glue_source MEDIUMTEXT,
    glue_remark VARCHAR(128) NOT NULL,
    add_time DATETIME,
    update_time DATETIME
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS xxl_job_registry (
    id INT AUTO_INCREMENT PRIMARY KEY,
    registry_group VARCHAR(50) NOT NULL,
    registry_key VARCHAR(255) NOT NULL,
    registry_value VARCHAR(255) NOT NULL,
    update_time DATETIME,
    INDEX i_g_k_v (registry_group, registry_key, registry_value)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS xxl_job_lock (
    lock_name VARCHAR(50) NOT NULL PRIMARY KEY
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS xxl_job_user (
    id INT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(50) NOT NULL UNIQUE,
    password VARCHAR(50) NOT NULL,
    role TINYINT NOT NULL COMMENT '0=普通用户, 1=管理员',
    permission VARCHAR(255) COMMENT '执行器权限（逗号分隔多个）'
) ENGINE=InnoDB;

INSERT INTO xxl_job_user (username, password, role, permission) VALUES
    ('admin', 'e10adc3949ba59abbe56e057f20f883e', 1, NULL)
ON DUPLICATE KEY UPDATE username = username;

INSERT INTO xxl_job_lock (lock_name) VALUES ('schedule_lock')
ON DUPLICATE KEY UPDATE lock_name = lock_name;
