package com.clouddisk.metadata.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 机器客户端的一把 Access Key。SK 存的是密文（AES-GCM），不是明文也不是 hash。
 */
@Data
@TableName("access_key")
public class AccessKeyInfo {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String accessKey;

    private String secretCipher;

    private String status;

    private String description;

    private LocalDateTime createdAt;

    private LocalDateTime revokedAt;

    public enum Status {
        ACTIVE, REVOKED
    }
}
