package com.clouddisk.metadata.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("share_link")
public class ShareLink {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String token;

    private Long bucketId;

    private Long userId;

    /** JSON 数组：被分享的对象键列表 */
    private String objectKeys;

    /** bcrypt 加密的密码，可空 */
    private String password;

    private LocalDateTime expireAt;

    /** 最大下载次数，0 表示不限 */
    private Integer maxDownloads;

    private Integer currentDownloads;

    private Status status;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    /**
     * 分享链接状态枚举
     * <ul>
     *   <li>ACTIVE — 有效，可正常访问</li>
     *   <li>EXPIRED — 已过期（超时或下载次数用完）</li>
     *   <li>REVOKED — 已被创建者撤销</li>
     * </ul>
     */
    public enum Status {
        ACTIVE, EXPIRED, REVOKED
    }
}
