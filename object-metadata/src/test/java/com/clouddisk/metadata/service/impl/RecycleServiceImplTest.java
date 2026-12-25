package com.clouddisk.metadata.service.impl;

import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.exception.BaseException;
import com.clouddisk.metadata.entity.BucketInfo;
import com.clouddisk.metadata.entity.ObjectInfo;
import com.clouddisk.metadata.dto.InternalBatchDeleteResponse;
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
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    private InternalBatchDeleteResponse batchResponse(List<String> deleted, Map<String, String> errors) {
        InternalBatchDeleteResponse.DeleteData data = new InternalBatchDeleteResponse.DeleteData();
        data.setDeleted(new ArrayList<>(deleted));
        data.setErrors(new LinkedHashMap<>(errors));
        InternalBatchDeleteResponse response = new InternalBatchDeleteResponse();
        response.setCode(200);
        response.setData(data);
        return response;
    }

    @Test
    @DisplayName("清空回收站：批量删除只删成功 key 的索引行，失败 key 保留")
    void emptyRecycleBinDeletesOnlySuccessfulKeys() {
        ObjectInfo a = recycled(10L, 1L);
        ObjectInfo b = recycled(11L, 1L);
        b.setObjectKey("/b.txt");
        when(bucketInfoMapper.selectList(any())).thenReturn(List.of(bucket(1L, 100L)));
        when(objectInfoMapper.selectList(any())).thenReturn(List.of(a, b));
        when(restTemplate.postForObject(anyString(), any(), eq(InternalBatchDeleteResponse.class), eq("bucket-1")))
                .thenReturn(batchResponse(List.of("a.txt"), Map.of("b.txt", "io error")));

        service.emptyRecycleBin(100L);

        ArgumentCaptor<Object> body = ArgumentCaptor.forClass(Object.class);
        verify(restTemplate).postForObject(
                eq("http://object-storage:38081/{bucket}?delete"),
                body.capture(), eq(InternalBatchDeleteResponse.class), eq("bucket-1"));
        @SuppressWarnings("unchecked")
        HttpEntity<Map<String, Object>> entity = (HttpEntity<Map<String, Object>>) body.getValue();
        assertEquals(MediaType.APPLICATION_JSON, entity.getHeaders().getContentType());
        assertEquals(List.of(MediaType.APPLICATION_JSON), entity.getHeaders().getAccept());
        @SuppressWarnings("unchecked")
        List<Map<String, String>> objects = (List<Map<String, String>>) entity.getBody().get("objects");
        assertEquals(List.of(Map.of("key", "a.txt"), Map.of("key", "b.txt")), objects);
        verify(objectInfoMapper, times(1)).delete(any());
    }

    @Test
    @DisplayName("清空回收站：整批调用超时保留全部索引行")
    void emptyRecycleBinKeepsRowsWhenStorageCallFails() {
        when(bucketInfoMapper.selectList(any())).thenReturn(List.of(bucket(1L, 100L)));
        when(objectInfoMapper.selectList(any())).thenReturn(List.of(recycled(10L, 1L)));
        when(restTemplate.postForObject(anyString(), any(), eq(InternalBatchDeleteResponse.class), eq("bucket-1")))
                .thenThrow(new ResourceAccessException("Read timed out"));

        service.emptyRecycleBin(100L);

        verify(objectInfoMapper, never()).delete(any());
    }

    @Test
    @DisplayName("过期清理：按 Bucket 批量调用，单 key 失败保留 RECYCLED 行")
    void cleanExpiredObjectsKeepsFailedKey() {
        ObjectInfo a = recycled(10L, 1L);
        ObjectInfo b = recycled(11L, 1L);
        b.setObjectKey("/b.txt");
        when(objectInfoMapper.selectList(any())).thenReturn(List.of(a, b));
        when(bucketInfoMapper.selectById(1L)).thenReturn(bucket(1L, 100L));
        when(restTemplate.postForObject(anyString(), any(), eq(InternalBatchDeleteResponse.class), eq("bucket-1")))
                .thenReturn(batchResponse(List.of("a.txt"), Map.of("b.txt", "io error")));

        service.cleanExpiredObjects();

        verify(restTemplate).postForObject(
                eq("http://object-storage:38081/{bucket}?delete"),
                any(), eq(InternalBatchDeleteResponse.class), eq("bucket-1"));
        verify(objectInfoMapper, times(1)).update(isNull(), any());
        verify(objectInfoMapper, times(1)).delete(any());
    }

    @Test
    @DisplayName("清空回收站：超过 100 个对象按片分多次调用")
    void emptyRecycleBinChunksByHundred() {
        List<ObjectInfo> objects = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            objects.add(recycled(1000L + i, 1L));
        }
        when(bucketInfoMapper.selectList(any())).thenReturn(List.of(bucket(1L, 100L)));
        when(objectInfoMapper.selectList(any())).thenReturn(objects);
        when(restTemplate.postForObject(anyString(), any(), eq(InternalBatchDeleteResponse.class), eq("bucket-1")))
                .thenAnswer(inv -> {
                    @SuppressWarnings("unchecked")
                    HttpEntity<Map<String, Object>> entity = (HttpEntity<Map<String, Object>>) inv.getArgument(1);
                    @SuppressWarnings("unchecked")
                    List<Map<String, String>> keys = (List<Map<String, String>>) entity.getBody().get("objects");
                    return batchResponse(keys.stream().map(k -> k.get("key")).toList(), Map.of());
                });

        service.emptyRecycleBin(100L);

        verify(restTemplate, times(2)).postForObject(
                eq("http://object-storage:38081/{bucket}?delete"),
                any(), eq(InternalBatchDeleteResponse.class), eq("bucket-1"));
        verify(objectInfoMapper, times(101)).delete(any());
    }
}
