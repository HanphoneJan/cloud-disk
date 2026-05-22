package com.clouddisk.metadata.dto;

import lombok.Data;
import java.util.List;

@Data
public class ShareCreateRequest {
    /** Bucket 名称 */
    private String bucketName;
    /** 分享的对象键列表 */
    private List<String> objectKeys;
    /** 可选密码 */
    private String password;
    /** 有效期（分钟）*/
    private Long expireMinutes;
    /** 最大下载次数 */
    private Integer maxDownloads;
}
