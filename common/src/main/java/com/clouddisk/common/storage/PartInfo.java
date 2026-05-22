package com.clouddisk.common.storage;

import lombok.Builder;
import lombok.Data;

/**
 * 分片信息
 */
@Data
@Builder
public class PartInfo {
    private int partNumber;
    private String etag;
    private long size;
}
