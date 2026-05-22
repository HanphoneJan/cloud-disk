package com.clouddisk.storage.dto;

import lombok.Builder;
import lombok.Data;

import java.io.InputStream;

/**
 * 对象数据 + 元数据 —— 将 getObject 和 headObject 合并为单次请求
 */
@Data
@Builder
public class ObjectData {
    private InputStream inputStream;
    private String etag;
    private long size;
    private String contentType;
}
