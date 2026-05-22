package com.clouddisk.metadata.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("bucket_info")
public class BucketInfo {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String bucketName;

    private String region;

    private String storageType;

    private Long ownerUserId;

    private Status status;

    private Long quotaBytes;

    private Long usedBytes;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    public enum Status {
        ACTIVE, DELETED
    }
}
