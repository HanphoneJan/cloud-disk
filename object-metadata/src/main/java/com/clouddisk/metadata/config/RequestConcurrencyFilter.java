package com.clouddisk.metadata.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.Semaphore;

/**
 * metadata 的请求并发闸门。
 *
 * <p>开启虚拟线程后 Tomcat 的 {@code VirtualThreadExecutor} 不再按平台线程池限制并发：
 * 突发流量下所有请求会同时进入 Spring MVC / MyBatis / ShardingSphere，单请求状态叠加
 * 会耗尽 256m 堆（500 并发混合负载、2000 并发尖峰均实测 OOM）。这里用信号量把同时
 * 在业务链路上的请求数限制在配置值内，超出的请求以虚拟线程在信号量上等待（不再持有
 * 后续业务对象），既保留虚拟线程消除平台线程数的收益，又给内存一个上界。
 *
 * <p>默认 500，可通过 {@code clouddisk.servlet.max-concurrent-requests}
 * / 环境变量 {@code MAX_CONCURRENT_REQUESTS} 调整；actuator 健康检查不排队。
 */
@Slf4j
@Component
public class RequestConcurrencyFilter extends OncePerRequestFilter {

    private final Semaphore permits;

    public RequestConcurrencyFilter(
            @Value("${clouddisk.servlet.max-concurrent-requests:500}") int maxConcurrentRequests) {
        if (maxConcurrentRequests <= 0) {
            throw new IllegalArgumentException("clouddisk.servlet.max-concurrent-requests 必须大于 0");
        }
        this.permits = new Semaphore(maxConcurrentRequests, true);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri != null && (uri.equals("/actuator") || uri.startsWith("/actuator/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        boolean acquired = false;
        try {
            permits.acquire();
            acquired = true;
            filterChain.doFilter(request, response);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            response.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE, "Too many concurrent requests");
        } finally {
            if (acquired) {
                permits.release();
            }
        }
    }
}
