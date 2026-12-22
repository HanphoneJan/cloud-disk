package com.clouddisk.metadata.consumer;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.clouddisk.common.constant.RedisKeyConstants;
import com.clouddisk.metadata.entity.BucketInfo;
import com.clouddisk.metadata.entity.ObjectInfo;
import com.clouddisk.metadata.mapper.BucketInfoMapper;
import com.clouddisk.metadata.mapper.ObjectInfoMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * RabbitMQ 消费者：处理对象创建事件
 * 接收到 object-storage 的消息后写入 object_info 索引表
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ObjectCreatedConsumer {

    private final ObjectInfoMapper objectInfoMapper;
    private final BucketInfoMapper bucketInfoMapper;
    private final RedissonClient redissonClient;

    @Transactional
    @RabbitListener(queues = "object.created")
    public void onObjectCreated(Map<String, Object> payload) {
        String bucketName = (String) payload.get("bucketName");
        String objectKey = (String) payload.get("objectKey");
        String etag = (String) payload.get("etag");
        Long size = toLong(payload.get("size"));
        String md5Hash = (String) payload.get("md5Hash");
        String contentType = (String) payload.get("contentType");
        Long userId = toLong(payload.get("userId"));

        log.info("收到 OBJECT_CREATED 事件: bucket={}, objectKey={}, size={}",
                bucketName, objectKey, size);

        // 查询 Bucket
        BucketInfo bucket = bucketInfoMapper.selectOne(
                new LambdaQueryWrapper<BucketInfo>()
                        .eq(BucketInfo::getBucketName, bucketName));
        if (bucket == null) {
            log.error("Bucket 不存在: {}", bucketName);
            return;
        }

        // UPSERT: 已存在则更新，不存在则插入
        ObjectInfo existing = objectInfoMapper.selectOne(
                new LambdaQueryWrapper<ObjectInfo>()
                        .eq(ObjectInfo::getBucketId, bucket.getId())
                        .eq(ObjectInfo::getObjectKey, objectKey));

        // 计算 usedBytes 增量: 新文件 size 与旧文件 size 之差，用于精确更新 Bucket 存储量
        long sizeDelta = size != null ? size : 0L;

        if (existing != null) {
            sizeDelta = sizeDelta - (existing.getSize() != null ? existing.getSize() : 0L);
            objectInfoMapper.update(null,
                    new LambdaUpdateWrapper<ObjectInfo>()
                            .eq(ObjectInfo::getId, existing.getId())
                            .eq(ObjectInfo::getBucketId, bucket.getId())
                            .set(ObjectInfo::getEtag, etag)
                            .set(ObjectInfo::getSize, size)
                            .set(ObjectInfo::getContentType, contentType)
                            .set(ObjectInfo::getMd5Hash, md5Hash)
                            .set(ObjectInfo::getUploadUserId, userId != null ? userId : 0L)
                            .set(ObjectInfo::getStatus, ObjectInfo.Status.NORMAL));
        } else {
            ObjectInfo info = new ObjectInfo();
            info.setBucketId(bucket.getId());
            info.setObjectKey(objectKey);
            info.setEtag(etag != null ? etag : "");
            info.setSize(size != null ? size : 0L);
            info.setContentType(contentType != null ? contentType : "application/octet-stream");
            info.setMd5Hash(md5Hash != null ? md5Hash : "");
            info.setUploadUserId(userId != null ? userId : 0L);
            info.setStatus(ObjectInfo.Status.NORMAL);
            objectInfoMapper.insert(info);
        }

        // 原子更新 Bucket 使用量（避免 read-modify-write 丢失更新）
        if (sizeDelta != 0) {
            bucketInfoMapper.updateUsedBytes(bucket.getId(), sizeDelta);
        }

        // 清除对象元数据缓存
        redissonClient.getBucket(RedisKeyConstants.KEY_OBJECT_INFO + bucketName + ":" + objectKey).delete();

        log.info("对象索引已写入: bucket={}, objectKey={}, etag={}", bucketName, objectKey, etag);
    }

    private Long toLong(Object value) {
        if (value == null) return 0L;
        if (value instanceof Number n) return n.longValue();
        return 0L;
    }
}
