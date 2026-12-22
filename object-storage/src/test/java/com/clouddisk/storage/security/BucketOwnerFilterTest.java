package com.clouddisk.storage.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@DisplayName("BucketOwnerFilter — Bucket 归属校验")
class BucketOwnerFilterTest {

    private BucketOwnerResolver ownerResolver;
    private BucketOwnerFilter filter;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private FilterChain chain;

    @BeforeEach
    void setUp() {
        ownerResolver = mock(BucketOwnerResolver.class);
        filter = new BucketOwnerFilter(ownerResolver, new ObjectMapper(), "test-internal-token");
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
        chain = mock(FilterChain.class);
    }

    @Test
    @DisplayName("归属人访问放行")
    void shouldPassOwner() throws Exception {
        when(ownerResolver.ownerOf("my-bucket")).thenReturn(1L);
        request.setRequestURI("/my-bucket/file.txt");
        request.addHeader("X-User-Id", "1");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("非归属人返回 403 AccessDenied")
    void shouldRejectNonOwner() throws Exception {
        when(ownerResolver.ownerOf("my-bucket")).thenReturn(1L);
        request.setRequestURI("/my-bucket/file.txt");
        request.addHeader("X-User-Id", "2");

        filter.doFilter(request, response, chain);

        verify(chain, never()).doFilter(any(), any());
        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("AccessDenied"));
    }

    @Test
    @DisplayName("没有用户身份返回 403")
    void shouldRejectMissingIdentity() throws Exception {
        request.setRequestURI("/my-bucket/file.txt");

        filter.doFilter(request, response, chain);

        verify(chain, never()).doFilter(any(), any());
        assertEquals(403, response.getStatus());
        verify(ownerResolver, never()).ownerOf(anyString());
    }

    @Test
    @DisplayName("Bucket 不存在返回 404 NoSuchBucket")
    void shouldReturn404WhenBucketMissing() throws Exception {
        when(ownerResolver.ownerOf("ghost")).thenReturn(null);
        request.setRequestURI("/ghost/file.txt");
        request.addHeader("X-User-Id", "1");

        filter.doFilter(request, response, chain);

        verify(chain, never()).doFilter(any(), any());
        assertEquals(404, response.getStatus());
        assertTrue(response.getContentAsString().contains("NoSuchBucket"));
    }

    @Test
    @DisplayName("根路径没有 Bucket 段，直接放行")
    void shouldPassRootPath() throws Exception {
        request.setRequestURI("/");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verifyNoInteractions(ownerResolver);
    }

    @Test
    @DisplayName("Actuator 健康与指标端点不需要用户身份")
    void shouldPassActuatorEndpoints() throws Exception {
        for (String path : new String[]{"/actuator", "/actuator/health", "/actuator/prometheus"}) {
            MockHttpServletRequest req = new MockHttpServletRequest();
            MockHttpServletResponse resp = new MockHttpServletResponse();
            FilterChain c = mock(FilterChain.class);
            req.setRequestURI(path);
            filter.doFilter(req, resp, c);
            verify(c).doFilter(req, resp);
            assertEquals(200, resp.getStatus());
        }
    }

    @Test
    @DisplayName("服务间令牌放行，无需用户身份与归属查询")
    void shouldPassInternalToken() throws Exception {
        request.setRequestURI("/my-bucket/file.txt");
        request.addHeader(BucketOwnerFilter.INTERNAL_TOKEN_HEADER, "test-internal-token");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verifyNoInteractions(ownerResolver);
    }

    @Test
    @DisplayName("错误的内部令牌不放行")
    void shouldRejectWrongInternalToken() throws Exception {
        request.setRequestURI("/my-bucket/file.txt");
        request.addHeader(BucketOwnerFilter.INTERNAL_TOKEN_HEADER, "wrong-token");

        filter.doFilter(request, response, chain);

        verify(chain, never()).doFilter(any(), any());
        assertEquals(403, response.getStatus());
    }

    @Test
    @DisplayName("首段解析：去掉前导斜杠，取到第一个 / 之前")
    void shouldParseFirstSegment() {
        assertEquals("bucket", BucketOwnerFilter.firstPathSegment("/bucket/a/b.txt"));
        assertEquals("bucket", BucketOwnerFilter.firstPathSegment("//bucket/a"));
        assertEquals("bucket", BucketOwnerFilter.firstPathSegment("/bucket"));
        assertNull(BucketOwnerFilter.firstPathSegment("/"));
        assertNull(BucketOwnerFilter.firstPathSegment(""));
        assertNull(BucketOwnerFilter.firstPathSegment(null));
    }
}
