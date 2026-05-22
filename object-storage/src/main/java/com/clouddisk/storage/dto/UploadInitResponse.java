package com.clouddisk.storage.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UploadInitResponse {
    private String objectKey;
    private String etag;
    private boolean instant;

    public static UploadInitResponse instant(String objectKey, String etag) {
        return UploadInitResponse.builder().objectKey(objectKey).etag(etag).instant(true).build();
    }

    public static UploadInitResponse uploaded(String objectKey, String etag) {
        return UploadInitResponse.builder().objectKey(objectKey).etag(etag).instant(false).build();
    }
}
