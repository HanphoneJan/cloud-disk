package com.clouddisk.storage.dto;

import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlRootElement;
import lombok.Data;

import java.util.List;

@Data
@JacksonXmlRootElement(localName = "CompleteMultipartUpload")
public class CompleteMultipartUploadRequest {

    @JacksonXmlElementWrapper(useWrapping = false)
    @JacksonXmlProperty(localName = "Part")
    private List<PartInfo> parts;

    @Data
    public static class PartInfo {
        @JacksonXmlProperty(localName = "PartNumber")
        private int partNumber;

        @JacksonXmlProperty(localName = "ETag")
        private String etag;
    }
}
