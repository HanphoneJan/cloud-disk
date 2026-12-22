package com.clouddisk.metadata.consumer;

import com.clouddisk.metadata.entity.BucketInfo;
import com.clouddisk.metadata.entity.ObjectInfo;
import com.clouddisk.metadata.mapper.BucketInfoMapper;
import com.clouddisk.metadata.mapper.ObjectInfoMapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.clouddisk.metadata.entity.ObjectInfo;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("ObjectCreatedConsumer — 已存在行状态恢复")
class ObjectCreatedConsumerTest {

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), ObjectInfo.class);
    }

    private ObjectInfoMapper objectInfoMapper;
    private BucketInfoMapper bucketInfoMapper;
    private RedissonClient redissonClient;
    private RBucket<Object> redisBucket;
    private ObjectCreatedConsumer consumer;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        objectInfoMapper = mock(ObjectInfoMapper.class);
        bucketInfoMapper = mock(BucketInfoMapper.class);
        redissonClient = mock(RedissonClient.class);
        redisBucket = mock(RBucket.class);
        when(redissonClient.getBucket(anyString())).thenReturn(redisBucket);
        consumer = new ObjectCreatedConsumer(objectInfoMapper, bucketInfoMapper, redissonClient);
    }

    @Test
    @DisplayName("对 RECYCLED 行收到 Created 事件后更新字段并恢复 NORMAL")
    void recreatesRecycledRowAsNormal() {
        BucketInfo bucket = new BucketInfo();
        bucket.setId(5L);
        bucket.setBucketName("b");
        bucket.setStatus(BucketInfo.Status.ACTIVE);
        when(bucketInfoMapper.selectOne(any())).thenReturn(bucket);

        ObjectInfo existing = new ObjectInfo();
        existing.setId(9L);
        existing.setBucketId(5L);
        existing.setObjectKey("/a");
        existing.setSize(3L);
        existing.setStatus(ObjectInfo.Status.RECYCLED);
        when(objectInfoMapper.selectOne(any())).thenReturn(existing);

        consumer.onObjectCreated(Map.of(
                "bucketName", "b", "objectKey", "/a", "etag", "etag-new",
                "size", 3L, "md5Hash", "md5", "contentType", "text/plain", "userId", 7L));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaUpdateWrapper<ObjectInfo>> captor =
                ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(objectInfoMapper).update(isNull(), captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertNotNull(sqlSet);
        assertTrue(sqlSet.contains("status"), "update 应包含 status 字段: " + sqlSet);
        verify(bucketInfoMapper, never()).updateUsedBytes(anyLong(), anyLong());
    }
}
