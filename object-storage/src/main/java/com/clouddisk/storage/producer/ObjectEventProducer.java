package com.clouddisk.storage.producer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.clouddisk.storage.config.RabbitMqConfig;
import com.clouddisk.storage.entity.OutboxMessage;
import com.clouddisk.storage.mapper.OutboxMessageMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class ObjectEventProducer {

    private final RabbitTemplate rabbitTemplate;
    private final OutboxMessageMapper outboxMessageMapper;
    private final ObjectMapper objectMapper;

    public void sendObjectCreatedEvent(String bucketName, String objectKey,
            String etag, long size, String md5Hash, String contentType, Long userId) {
        Map<String, Object> payload = Map.of(
                "bucketName", bucketName,
                "objectKey", objectKey,
                "etag", etag,
                "size", size,
                "md5Hash", md5Hash != null ? md5Hash : "",
                "contentType", contentType,
                "userId", userId != null ? userId : 0L);

        try {
            String payloadJson = objectMapper.writeValueAsString(payload);

            // 1. 写入 outbox 表 (PENDING)
            OutboxMessage outbox = new OutboxMessage()
                    .setMessageType("OBJECT_CREATED")
                    .setPayload(payloadJson)
                    .setStatus("PENDING")
                    .setRetryCount(0)
                    .setCreatedAt(LocalDateTime.now());
            outboxMessageMapper.insert(outbox);

            // 2. 发送 RabbitMQ 消息
            rabbitTemplate.convertAndSend(
                    RabbitMqConfig.EXCHANGE_NAME, "object.created", payload);

            // 3. MQ 发送成功后标记 SUCCESS
            outbox.setStatus("SUCCESS");
            outboxMessageMapper.updateById(outbox);

            log.info("OBJECT_CREATED 事件已发送: bucket={}, objectKey={}", bucketName, objectKey);

        } catch (AmqpException e) {
            log.error("RabbitMQ 发送失败，outbox 记录保持 PENDING 待重试: bucket={}, objectKey={}",
                    bucketName, objectKey, e);
            throw new RuntimeException("RabbitMQ send failed, outbox PENDING for retry", e);
        } catch (JsonProcessingException e) {
            log.error("消息序列化失败", e);
            throw new com.clouddisk.common.exception.BaseException(
                    com.clouddisk.common.enums.S3ErrorCode.INTERNAL_ERROR, "Event serialization failed");
        }
    }

    public void sendObjectDeletedEvent(String bucketName, String objectKey) {
        Map<String, Object> payload = Map.of(
                "bucketName", bucketName,
                "objectKey", objectKey);

        try {
            String payloadJson = objectMapper.writeValueAsString(payload);

            OutboxMessage outbox = new OutboxMessage()
                    .setMessageType("OBJECT_DELETED")
                    .setPayload(payloadJson)
                    .setStatus("PENDING")
                    .setRetryCount(0)
                    .setCreatedAt(LocalDateTime.now());
            outboxMessageMapper.insert(outbox);

            rabbitTemplate.convertAndSend(
                    RabbitMqConfig.EXCHANGE_NAME, "object.deleted", payload);

            outbox.setStatus("SUCCESS");
            outboxMessageMapper.updateById(outbox);

            log.info("OBJECT_DELETED 事件已发送: bucket={}, objectKey={}", bucketName, objectKey);

        } catch (AmqpException e) {
            log.error("RabbitMQ 删除事件发送失败，outbox 记录保持 PENDING 待重试: bucket={}, objectKey={}",
                    bucketName, objectKey, e);
            throw new RuntimeException("RabbitMQ send failed, outbox PENDING for retry", e);
        } catch (JsonProcessingException e) {
            log.error("删除事件序列化失败", e);
            throw new com.clouddisk.common.exception.BaseException(
                    com.clouddisk.common.enums.S3ErrorCode.INTERNAL_ERROR, "Event serialization failed");
        }
    }
}
