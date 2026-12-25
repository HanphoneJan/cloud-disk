package com.clouddisk.metadata.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * object-storage 内部批量删除接口的 JSON 响应：POST /{bucket}?delete（非 S3 请求返回 Result）。
 * data 同时带 Deleted 与 Errors，Errors 的 key 是去掉前导 / 的规范化对象 key。
 */
@Data
public class InternalBatchDeleteResponse {

    private int code;
    private String message;
    private DeleteData data;

    @Data
    public static class DeleteData {
        @JsonProperty("Deleted")
        private List<String> deleted = new ArrayList<>();
        @JsonProperty("Errors")
        private Map<String, String> errors = new LinkedHashMap<>();
    }
}
