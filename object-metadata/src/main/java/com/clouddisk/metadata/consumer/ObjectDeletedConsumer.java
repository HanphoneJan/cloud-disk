package com.clouddisk.metadata.consumer;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.clouddisk.metadata.entity.BucketInfo;
import com.clouddisk.metadata.entity.ObjectInfo;
import com.clouddisk.metadata.mapper.BucketInfoMapper;
import com.clouddisk.metadata.mapper.ObjectInfoMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * RabbitMQ 消费者：处理对象删除事件
 * 接收到 object-storage 的删除消息后将 object_info 状态标记为 RECYCLED（软删除）
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ObjectDeletedConsumer {

    private final ObjectInfoMapper objectInfoMapper;
    private final BucketInfoMapper bucketInfoMapper;

    @Transactional
    @RabbitListener(queues = "object.deleted")
    public void onObjectDeleted(Map<String, Object> payload) {
        String bucketName = (String) payload.get("bucketName");
        String objectKey = (String) payload.get("objectKey");

        log.info("收到 OBJECT_DELETED 事件: bucket={}, objectKey={}", bucketName, objectKey);

        BucketInfo bucket = bucketInfoMapper.selectOne(
                new LambdaQueryWrapper<BucketInfo>()
                        .eq(BucketInfo::getBucketName, bucketName));
        if (bucket == null) {
            log.error("Bucket 不存在: {}", bucketName);
            return;
        }

        ObjectInfo existing = objectInfoMapper.selectOne(
                new LambdaQueryWrapper<ObjectInfo>()
                        .eq(ObjectInfo::getBucketId, bucket.getId())
                        .eq(ObjectInfo::getObjectKey, objectKey));

        if (existing != null && existing.getStatus() != ObjectInfo.Status.RECYCLED) {
            objectInfoMapper.update(null,
                    new LambdaUpdateWrapper<ObjectInfo>()
                            .eq(ObjectInfo::getId, existing.getId())
                            .eq(ObjectInfo::getBucketId, bucket.getId())
                            .set(ObjectInfo::getStatus, ObjectInfo.Status.RECYCLED));
            log.info("对象已标记为回收站: bucket={}, objectKey={}", bucketName, objectKey);
        }
    }
}
