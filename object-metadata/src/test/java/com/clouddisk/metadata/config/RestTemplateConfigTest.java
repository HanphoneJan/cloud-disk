package com.clouddisk.metadata.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.web.client.RestTemplate;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("RestTemplateConfig — 内部调用令牌注入")
class RestTemplateConfigTest {

    @Test
    @DisplayName("每个请求都带 X-Internal-Token")
    void addsInternalTokenHeader() throws Exception {
        RestTemplate restTemplate = new RestTemplateConfig().restTemplate("secret-token");
        assertEquals(1, restTemplate.getInterceptors().size());

        MockClientHttpRequest request = new MockClientHttpRequest(
                HttpMethod.DELETE, URI.create("http://object-storage:38081/bucket/key"));
        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        ClientHttpResponse response = mock(ClientHttpResponse.class);
        when(execution.execute(any(), any())).thenReturn(response);

        restTemplate.getInterceptors().get(0).intercept(request, new byte[0], execution);

        assertEquals("secret-token", request.getHeaders().getFirst("X-Internal-Token"));
    }
}
