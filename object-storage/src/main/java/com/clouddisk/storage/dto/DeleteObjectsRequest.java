package com.clouddisk.storage.dto;

import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlRootElement;
import lombok.Data;

import java.util.List;

@Data
@JacksonXmlRootElement(localName = "Delete")
public class DeleteObjectsRequest {

    @JacksonXmlElementWrapper(useWrapping = false)
    @JacksonXmlProperty(localName = "Object")
    private List<ObjectKey> objects;

    /** 是否为安静模式（只返回出错项） */
    @JacksonXmlProperty(localName = "Quiet")
    private boolean quiet;

    @Data
    public static class ObjectKey {
        @JacksonXmlProperty(localName = "Key")
        private String key;
    }
}
