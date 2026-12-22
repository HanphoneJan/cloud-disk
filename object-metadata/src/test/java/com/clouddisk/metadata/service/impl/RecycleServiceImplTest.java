package com.clouddisk.metadata.service.impl;

import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.exception.BaseException;
import com.clouddisk.metadata.entity.BucketInfo;
import com.clouddisk.metadata.entity.ObjectInfo;
import com.clouddisk.metadata.mapper.BucketInfoMapper;
import com.clouddisk.metadata.mapper.ObjectInfoMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.clouddisk.metadata.entity.ObjectInfo;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("RecycleServiceImpl — 恢复归属与存储删除失败处理")
class RecycleServiceImplTest {

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), ObjectInfo.class);
    }

    private ObjectInfoMapper objectInfoMapper;
    private BucketInfoMapper bucketInfoMapper;
    private RestTemplate restTemplate;
    private RecycleServiceImpl service;

    @BeforeEach
    void setUp() {
        objectInfoMapper = mock(ObjectInfoMapper.class);
        bucketInfoMapper = mock(BucketInfoMapper.class);
        restTemplate = mock(RestTemplate.class);
        service = new RecycleServiceImpl(objectInfoMapper, bucketInfoMapper, restTemplate);
    }

    private BucketInfo bucket(Long id, Long owner) {
        BucketInfo b = new BucketInfo();
        b.setId(id);
        b.setBucketName("bucket-" + id);
        b.setOwnerUserId(owner);
        b.setStatus(BucketInfo.Status.ACTIVE);
        return b;
    }

    private ObjectInfo recycled(Long id, Long bucketId) {
        ObjectInfo o = new ObjectInfo();
        o.setId(id);
        o.setBucketId(bucketId);
        o.setObjectKey("/a.txt");
        o.setStatus(ObjectInfo.Status.RECYCLED);
        o.setSize(3L);
        return o;
    }

    @Test
    @DisplayName("非 owner 恢复被拒绝")
    void restoreRejectsNonOwner() {
        when(bucketInfoMapper.selectById(1L)).thenReturn(bucket(1L, 100L));

        BaseException ex = assertThrows(BaseException.class,
                () -> service.restoreObject(10L, 1L, 200L));

        assertEquals(S3ErrorCode.ACCESS_DENIED, ex.getErrorCode());
        verify(objectInfoMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("owner 恢复 RECYCLED 对象为 NORMAL")
    void restoreAllowsOwner() {
        when(bucketInfoMapper.selectById(1L)).thenReturn(bucket(1L, 100L));
        when(objectInfoMapper.selectOne(any())).thenReturn(recycled(10L, 1L));

        service.restoreObject(10L, 1L, 100L);

        verify(objectInfoMapper).update(isNull(), any());
    }

    @Test
    @DisplayName("永久删除遇到 403 时不删索引行")
    void permanentDeleteKeepsRowOnForbiddenStorageDelete() {
        when(objectInfoMapper.selectOne(any())).thenReturn(recycled(10L, 1L));
        when(bucketInfoMapper.selectById(1L)).thenReturn(bucket(1L, 100L));
        doThrow(new HttpClientErrorException(HttpStatus.FORBIDDEN)).when(restTemplate)
                .delete(anyString(), any(), any());

        BaseException ex = assertThrows(BaseException.class,
                () -> service.permanentDelete(10L, 1L, 100L));

        assertEquals(S3ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
        verify(objectInfoMapper, never()).delete(any());
    }

    @Test
    @DisplayName("永久删除遇到 404 视作文件已不存在并删索引行")
    void permanentDeleteTreatsNotFoundAsMissing() {
        when(objectInfoMapper.selectOne(any())).thenReturn(recycled(10L, 1L));
        when(bucketInfoMapper.selectById(1L)).thenReturn(bucket(1L, 100L));
        doThrow(HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found",
                HttpHeaders.EMPTY, null, null)).when(restTemplate)
                .delete(anyString(), any(), any());

        service.permanentDelete(10L, 1L, 100L);

        verify(objectInfoMapper).delete(any());
    }
}
