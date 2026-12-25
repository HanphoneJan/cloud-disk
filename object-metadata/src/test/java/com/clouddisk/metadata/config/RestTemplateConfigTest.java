package com.clouddisk.metadata.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("RestTemplateConfig — 内部调用令牌与超时")
class RestTemplateConfigTest {

    @Test
    @DisplayName("每个请求都带 X-Internal-Token")
    void addsInternalTokenHeader() throws Exception {
        RestTemplate restTemplate = new RestTemplateConfig().restTemplate("secret-token", 1000, 10000);
        assertEquals(1, restTemplate.getInterceptors().size());

        MockClientHttpRequest request = new MockClientHttpRequest(
                HttpMethod.DELETE, URI.create("http://object-storage:38081/bucket/key"));
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        ClientHttpResponse response = mock(ClientHttpResponse.class);
        when(execution.execute(any(), any())).thenReturn(response);

        restTemplate.getInterceptors().get(0).intercept(request, new byte[0], execution);

        assertEquals("secret-token", request.getHeaders().getFirst("X-Internal-Token"));
    }

    @Test
    @DisplayName("连接与读取超时按配置写入请求工厂，默认不为无限等待")
    void configuresTimeouts() {
        // 不加拦截器时 getRequestFactory() 就是 SimpleClientHttpRequestFactory
        RestTemplate restTemplate = new RestTemplateConfig().restTemplate("", 1500, 12000);

        assertInstanceOf(SimpleClientHttpRequestFactory.class, restTemplate.getRequestFactory());
        SimpleClientHttpRequestFactory factory =
                (SimpleClientHttpRequestFactory) restTemplate.getRequestFactory();
        assertEquals(1500, ReflectionTestUtils.getField(factory, "connectTimeout"));
        assertEquals(12000, ReflectionTestUtils.getField(factory, "readTimeout"));
    }
}
