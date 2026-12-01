package com.clouddisk.storage.security;

import com.clouddisk.common.exception.BucketNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("BucketOwnerResolver — 归属查询与 5 分钟缓存")
class BucketOwnerResolverTest {

    private JdbcTemplate jdbcTemplate;
    private RBucket<String> cache;
    private BucketOwnerResolver resolver;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        RedissonClient redisson = mock(RedissonClient.class);
        cache = mock(RBucket.class);
        when(redisson.<String>getBucket(anyString())).thenReturn(cache);
        resolver = new BucketOwnerResolver(jdbcTemplate, redisson);
    }

    @Test
    @DisplayName("缓存命中就不查库")
    void shouldUseCache() {
        when(cache.get()).thenReturn("7");

        assertEquals(7L, resolver.ownerOf("my-bucket"));
        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    @DisplayName("缓存未命中：查库并回填 5 分钟")
    void shouldQueryAndCache() {
        when(cache.get()).thenReturn(null);
        when(jdbcTemplate.queryForList(anyString(), eq(Long.class), any(Object[].class)))
                .thenReturn(List.of(9L));

        assertEquals(9L, resolver.ownerOf("my-bucket"));
        verify(cache).set("9", 5L, TimeUnit.MINUTES);
    }

    @Test
    @DisplayName("Bucket 不存在返回 null，不写缓存")
    void shouldReturnNullWhenMissing() {
        when(cache.get()).thenReturn(null);
        when(jdbcTemplate.queryForList(anyString(), eq(Long.class), any(Object[].class)))
                .thenReturn(List.of());

        assertNull(resolver.ownerOf("ghost"));
        verify(cache, never()).set(anyString(), anyLong(), any());
    }

    @Test
    @DisplayName("查库异常转成 BucketNotFoundException")
    void shouldWrapDatabaseError() {
        when(cache.get()).thenReturn(null);
        when(jdbcTemplate.queryForList(anyString(), eq(Long.class), any(Object[].class)))
                .thenThrow(new RuntimeException("db down"));

        assertThrows(BucketNotFoundException.class, () -> resolver.ownerOf("my-bucket"));
    }
}
