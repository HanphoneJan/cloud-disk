package com.clouddisk.storage.producer;

import com.clouddisk.storage.entity.OutboxMessage;
import com.clouddisk.storage.mapper.OutboxMessageMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("ObjectEventProducer — 发布失败与 outbox 清理")
class ObjectEventProducerTest {

    private RabbitTemplate rabbitTemplate;
    private OutboxMessageMapper outboxMapper;
    private ObjectEventProducer producer;

    @BeforeEach
    void setUp() {
        rabbitTemplate = mock(RabbitTemplate.class);
        outboxMapper = mock(OutboxMessageMapper.class);
        when(outboxMapper.insert(any(OutboxMessage.class))).thenAnswer(inv -> {
            OutboxMessage msg = inv.getArgument(0);
            msg.setId(42L);
            return 1;
        });
        producer = new ObjectEventProducer(rabbitTemplate, outboxMapper, new ObjectMapper());
    }

    @Test
    @DisplayName("单段上传发布失败时清理刚插入的 outbox 行")
    void discardsOutboxWhenConfigured() {
        doThrow(new AmqpException("mq down")).when(rabbitTemplate)
                .convertAndSend(anyString(), anyString(), any(Object.class));

        org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () ->
                producer.sendObjectCreatedEvent(
                        "bucket", "/a", "etag", 3L, "md5", "text/plain", 1L, true));

        verify(outboxMapper).deleteById(42L);
    }

    @Test
    @DisplayName("分片等不回滚路径发布失败时保留 PENDING 供重试")
    void keepsOutboxWhenNotDiscarding() {
        doThrow(new AmqpException("mq down")).when(rabbitTemplate)
                .convertAndSend(anyString(), anyString(), any(Object.class));

        org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () ->
                producer.sendObjectCreatedEvent(
                        "bucket", "/a", "etag", 3L, "md5", "text/plain", 1L, false));

        verify(outboxMapper, never()).deleteById(anyLong());
    }
}
