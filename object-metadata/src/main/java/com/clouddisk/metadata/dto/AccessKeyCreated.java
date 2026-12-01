package com.clouddisk.metadata.dto;

import lombok.Builder;
import lombok.Data;

/**
 * 新建 Access Key 的返回。secret 只在这里出现一次，之后查列表拿不到。
 */
@Data
@Builder
public class AccessKeyCreated {
    private String accessKey;
    private String secretKey;
    private String description;
}
