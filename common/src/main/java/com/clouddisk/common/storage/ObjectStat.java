package com.clouddisk.common.storage;

import lombok.Builder;
import lombok.Data;

import java.time.ZonedDateTime;

/**
 * 对象元数据信息，替代 MinIO 的 StatObjectResponse
 */
@Data
@Builder
public class ObjectStat {
    private String etag;
    private long size;
    private String contentType;
    private ZonedDateTime lastModified;
}
