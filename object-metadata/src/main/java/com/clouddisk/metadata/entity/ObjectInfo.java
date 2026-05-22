package com.clouddisk.metadata.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("object_info")
public class ObjectInfo {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long bucketId;

    private String objectKey;

    private String etag;

    private Long size;

    private String contentType;

    private String md5Hash;

    private Long uploadUserId;

    private Status status;

    private String userMetadata;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    /**
     * 对象状态枚举
     * <ul>
     *   <li>NORMAL — 正常可见</li>
     *   <li>RECYCLED — 已移入回收站</li>
     *   <li>DELETED — 已标记删除</li>
     * </ul>
     */
    public enum Status {
        NORMAL, RECYCLED, DELETED
    }
}
