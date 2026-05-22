package com.clouddisk.storage.producer;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.clouddisk.storage.config.RabbitMqConfig;
import com.clouddisk.storage.entity.OutboxMessage;
import com.clouddisk.storage.mapper.OutboxMessageMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import com.xxl.job.core.handler.annotation.XxlJob;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Outbox 重试服务 —— 定时扫描 PENDING 消息并重试投递到 RabbitMQ
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRetryService {

    private final OutboxMessageMapper outboxMessageMapper;
    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;

    private static final int MAX_RETRY_COUNT = 5;
    private static final int BATCH_SIZE = 100;

    /**
     * 扫描 PENDING / FAILED 且未到最大重试次数的记录，重试投递到 RabbitMQ
     * XXL-Job 调度，建议每 30 秒执行一次
     */
    @XxlJob("outboxRetryHandler")
    public void retryPendingMessages() {
        List<OutboxMessage> pending = outboxMessageMapper.selectList(
                new LambdaQueryWrapper<OutboxMessage>()
                        .in(OutboxMessage::getStatus, "PENDING", "FAILED")
                        .lt(OutboxMessage::getRetryCount, MAX_RETRY_COUNT)
                        .last("LIMIT " + BATCH_SIZE));

        if (pending.isEmpty()) {
            return;
        }

        log.info("Outbox 重试: 发现 {} 条待处理消息", pending.size());

        for (OutboxMessage msg : pending) {
            try {
                String routingKey = getRoutingKey(msg.getMessageType());
                @SuppressWarnings("unchecked")
                Map<String, Object> payload = objectMapper.readValue(msg.getPayload(), Map.class);

                rabbitTemplate.convertAndSend(RabbitMqConfig.EXCHANGE_NAME, routingKey, payload);

                msg.setStatus("SUCCESS");
                msg.setRetryCount(msg.getRetryCount() + 1);
                outboxMessageMapper.updateById(msg);

                log.debug("Outbox 重试成功: id={}, messageType={}", msg.getId(), msg.getMessageType());
            } catch (Exception e) {
                log.error("Outbox 重试失败: id={}, messageType={}, retryCount={}",
                        msg.getId(), msg.getMessageType(), msg.getRetryCount(), e);

                msg.setStatus("FAILED");
                msg.setRetryCount(msg.getRetryCount() + 1);
                msg.setNextRetryAt(LocalDateTime.now().plusMinutes(5));
                outboxMessageMapper.updateById(msg);
            }
        }
    }

    /**
     * 清理超过最大重试次数且超过 24 小时的死信
     * XXL-Job 调度，建议每 1 小时执行一次
     */
    @XxlJob("outboxDeadCleanupHandler")
    public void cleanupDeadMessages() {
        List<OutboxMessage> dead = outboxMessageMapper.selectList(
                new LambdaQueryWrapper<OutboxMessage>()
                        .ge(OutboxMessage::getRetryCount, MAX_RETRY_COUNT)
                        .lt(OutboxMessage::getCreatedAt, LocalDateTime.now().minusHours(24))
                        .last("LIMIT " + BATCH_SIZE));

        for (OutboxMessage msg : dead) {
            outboxMessageMapper.deleteById(msg.getId());
            log.warn("Outbox 死信已清理: id={}, messageType={}, retryCount={}",
                    msg.getId(), msg.getMessageType(), msg.getRetryCount());
        }
    }

    private String getRoutingKey(String messageType) {
        return switch (messageType) {
            case "OBJECT_CREATED" -> "object.created";
            case "OBJECT_DELETED" -> "object.deleted";
            default -> "object.event";
        };
    }
}
