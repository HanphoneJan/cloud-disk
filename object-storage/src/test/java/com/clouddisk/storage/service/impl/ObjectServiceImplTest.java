package com.clouddisk.storage.service.impl;

import com.clouddisk.common.exception.BaseException;
import com.clouddisk.common.enums.S3ErrorCode;
import com.clouddisk.common.storage.DeleteResult;
import com.clouddisk.common.storage.ObjectStat;
import com.clouddisk.common.storage.StorageBackend;
import com.clouddisk.storage.backend.StorageBackendFactory;
import com.clouddisk.storage.dto.UploadInitResponse;
import com.clouddisk.storage.producer.ObjectEventProducer;
import com.clouddisk.storage.security.BucketOwnerResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("ObjectServiceImpl — 秒传与复制归属")
class ObjectServiceImplTest {

    private StorageBackendFactory backendFactory;
    private RedissonClient redissonClient;
    private ObjectEventProducer eventProducer;
    private BucketOwnerResolver ownerResolver;
    private StorageBackend backend;
    private RBucket<Object> redisBucket;
    private ObjectServiceImpl service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        backendFactory = mock(StorageBackendFactory.class);
        redissonClient = mock(RedissonClient.class);
        eventProducer = mock(ObjectEventProducer.class);
        ownerResolver = mock(BucketOwnerResolver.class);
        backend = mock(StorageBackend.class);
        redisBucket = mock(RBucket.class);

        when(backendFactory.getBackend(anyString())).thenReturn(backend);
        when(redissonClient.getBucket(anyString())).thenReturn(redisBucket);
        when(redisBucket.setIfAbsent(anyString(), any(java.time.Duration.class))).thenReturn(true);
        when(backend.bucketExists(anyString())).thenReturn(true);
        service = new ObjectServiceImpl(backendFactory, redissonClient, eventProducer, ownerResolver);
    }

    @Test
    @DisplayName("秒传同 key 命中：返回真实 ETag 并补发 Created 事件")
    void instantHitRepairsIndexEvent() {
        when(redisBucket.get()).thenReturn("/file.txt");
        ObjectStat stat = ObjectStat.builder()
                .etag("etag-real").size(5L).contentType("text/plain").build();
        when(backend.statObject("my-bucket", "/file.txt")).thenReturn(stat);

        UploadInitResponse response = service.putObject(
                "my-bucket", "/file.txt", "text/plain",
                new ByteArrayInputStream("hello".getBytes()), 5L, "md5-1", 7L);

        assertTrue(response.isInstant());
        assertEquals("/file.txt", response.getObjectKey());
        assertEquals("etag-real", response.getEtag());
        verify(eventProducer).sendObjectCreatedEvent(
                eq("my-bucket"), eq("/file.txt"), eq("etag-real"), eq(5L),
                eq("md5-1"), eq("text/plain"), eq(7L));
        verify(backend, never()).putObject(anyString(), anyString(), anyString(), any(), anyLong());
    }

    @Test
    @DisplayName("秒传命中补发事件按 5 分钟节流")
    void instantHitThrottlesIndexRepairEvent() {
        when(redisBucket.get()).thenReturn("/file.txt");
        when(redisBucket.setIfAbsent(anyString(), any(java.time.Duration.class))).thenReturn(false);
        ObjectStat stat = ObjectStat.builder()
                .etag("etag-real").size(5L).contentType("text/plain").build();
        when(backend.statObject("my-bucket", "/file.txt")).thenReturn(stat);

        UploadInitResponse response = service.putObject(
                "my-bucket", "/file.txt", "text/plain",
                new ByteArrayInputStream("hello".getBytes()), 5L, "md5-1", 7L);

        assertTrue(response.isInstant());
        verify(eventProducer, never()).sendObjectCreatedEvent(
                anyString(), anyString(), anyString(), anyLong(), any(), any(), any());
    }

    @Test
    @DisplayName("秒传缓存是另一个 key 时按普通上传处理，请求 key 真正写入")
    void instantHitForDifferentKeyFallsBackToNormalUpload() {
        when(redisBucket.get()).thenReturn("/old.txt");
        when(backend.statObject("my-bucket", "/new.txt")).thenReturn(
                ObjectStat.builder().etag("etag-new").size(5L).contentType("text/plain").build());

        UploadInitResponse response = service.putObject(
                "my-bucket", "/new.txt", "text/plain",
                new ByteArrayInputStream("hello".getBytes()), 5L, "md5-1", 7L);

        assertFalse(response.isInstant());
        assertEquals("/new.txt", response.getObjectKey());
        verify(backend).putObject(eq("my-bucket"), eq("/new.txt"), eq("text/plain"), any(), eq(5L));
        verify(eventProducer).sendObjectCreatedEvent(
                eq("my-bucket"), eq("/new.txt"), eq("etag-new"), eq(5L),
                eq("md5-1"), eq("text/plain"), eq(7L), eq(true));
    }

    @Test
    @DisplayName("跨用户复制源 Bucket 被拒绝")
    void copyRejectsForeignSourceBucket() {
        when(ownerResolver.ownerOf("victim")).thenReturn(1L);

        BaseException ex = assertThrows(BaseException.class, () ->
                service.copyObject("victim", "/a", "mine", "/b", 2L));

        assertEquals(S3ErrorCode.ACCESS_DENIED, ex.getErrorCode());
        verify(backend, never()).copyObject(anyString(), anyString(), anyString(), anyString());
        verify(backendFactory, never()).getBackend(anyString());
    }

    @Test
    @DisplayName("复制源 Bucket 归属本人时放行")
    void copyAllowsOwnSourceBucket() {
        when(ownerResolver.ownerOf("mine")).thenReturn(2L);
        when(backend.copyObject("mine", "/a", "dest", "/b"))
                .thenReturn(ObjectStat.builder().etag("etag-copy").build());

        Map<String, String> result = service.copyObject("mine", "/a", "dest", "/b", 2L);

        assertEquals("etag-copy", result.get("ETag"));
        verify(backend).copyObject("mine", "/a", "dest", "/b");
    }

    @Test
    @DisplayName("批量删除只对成功 key 发事件，失败 key 留在结果里")
    void batchDeleteEmitsEventsOnlyForDeletedKeys() {
        DeleteResult result = new DeleteResult();
        result.addDeleted("a.txt");
        result.addError("b.txt", "io error");
        when(backend.removeObjects("my-bucket", List.of("a.txt", "b.txt"))).thenReturn(result);

        DeleteResult actual = service.deleteObjects("my-bucket", List.of("a.txt", "b.txt"));

        assertEquals(List.of("a.txt"), actual.getDeleted());
        assertEquals("io error", actual.getErrors().get("b.txt"));
        verify(eventProducer).sendObjectDeletedEvent("my-bucket", "a.txt");
        verify(eventProducer, never()).sendObjectDeletedEvent("my-bucket", "b.txt");
    }

    @Test
    @DisplayName("批量删除后端整批异常时抛 INTERNAL_ERROR，不发任何事件")
    void batchDeleteBackendFailureThrows() {
        when(backend.removeObjects("my-bucket", List.of("a.txt")))
                .thenThrow(new RuntimeException("minio down"));

        BaseException ex = assertThrows(BaseException.class,
                () -> service.deleteObjects("my-bucket", List.of("a.txt")));

        assertEquals(S3ErrorCode.INTERNAL_ERROR, ex.getErrorCode());
        verify(eventProducer, never()).sendObjectDeletedEvent(anyString(), anyString());
    }
}
