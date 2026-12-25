package com.clouddisk.metadata.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("InternalBatchDeleteResponse — 与 object-storage 批量删除 JSON 响应对齐")
class InternalBatchDeleteResponseTest {

    @Test
    @DisplayName("解析 Result 包装里的 Deleted 与 Errors")
    void parsesDeletedAndErrors() throws Exception {
        String json = "{\"code\":200,\"message\":\"OK\",\"data\":"
                + "{\"Deleted\":[\"a.txt\"],\"Errors\":{\"b.txt\":\"io error\"}}}";

        InternalBatchDeleteResponse response = new ObjectMapper()
                .readValue(json, InternalBatchDeleteResponse.class);

        assertEquals(200, response.getCode());
        assertEquals(List.of("a.txt"), response.getData().getDeleted());
        assertEquals(Map.of("b.txt", "io error"), response.getData().getErrors());
    }
}
