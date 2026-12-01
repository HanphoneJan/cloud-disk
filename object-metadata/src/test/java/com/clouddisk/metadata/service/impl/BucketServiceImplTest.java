package com.clouddisk.metadata.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.clouddisk.common.exception.BucketAlreadyExistsException;
import com.clouddisk.metadata.entity.BucketInfo;
import com.clouddisk.metadata.mapper.BucketInfoMapper;
import com.clouddisk.metadata.mapper.ObjectInfoMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@DisplayName("BucketServiceImpl.createBucket — 重名与复活")
class BucketServiceImplTest {

    private BucketInfoMapper bucketInfoMapper;
    private BucketServiceImpl service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        bucketInfoMapper = mock(BucketInfoMapper.class);
        ObjectInfoMapper objectInfoMapper = mock(ObjectInfoMapper.class);
        RedissonClient redisson = mock(RedissonClient.class);
        RBucket<Object> cache = mock(RBucket.class);
        when(redisson.getBucket(anyString())).thenReturn(cache);
        service = new BucketServiceImpl(bucketInfoMapper, objectInfoMapper, redisson);
    }

    @Test
    @DisplayName("同名 ACTIVE 桶：409 BucketAlreadyExists")
    void shouldRejectActiveDuplicate() {
        BucketInfo active = bucket(1L, BucketInfo.Status.ACTIVE);
        when(bucketInfoMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(active);

        assertThrows(BucketAlreadyExistsException.class,
                () -> service.createBucket("test-benchmark", null, null, 1L));
        verify(bucketInfoMapper, never()).insert(any(BucketInfo.class));
    }

    @Test
    @DisplayName("同名 DELETED 桶：复用该行复活，不再撞唯一索引")
    void shouldResurrectDeletedBucket() {
        BucketInfo deleted = bucket(3L, BucketInfo.Status.DELETED);
        deleted.setUsedBytes(123L);
        when(bucketInfoMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(deleted);

        BucketInfo created = service.createBucket("test-benchmark", "us-east-1", "LOCAL", 7L);

        assertEquals(3L, created.getId());
        assertEquals(BucketInfo.Status.ACTIVE, created.getStatus());
        assertEquals(7L, created.getOwnerUserId());
        assertEquals("LOCAL", created.getStorageType());
        assertEquals(0L, created.getUsedBytes());
        verify(bucketInfoMapper).updateById(deleted);
        verify(bucketInfoMapper, never()).insert(any(BucketInfo.class));
    }

    @Test
    @DisplayName("完全没有同名行：正常插入")
    void shouldInsertNewBucket() {
        when(bucketInfoMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);

        service.createBucket("brand-new", null, null, 1L);

        verify(bucketInfoMapper).insert(any(BucketInfo.class));
    }

    private static BucketInfo bucket(Long id, BucketInfo.Status status) {
        BucketInfo info = new BucketInfo();
        info.setId(id);
        info.setBucketName("test-benchmark");
        info.setStatus(status);
        info.setOwnerUserId(1L);
        info.setStorageType("MINIO");
        info.setRegion("us-east-1");
        return info;
    }
}
