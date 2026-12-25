package com.clouddisk.metadata.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("RequestConcurrencyFilter — 虚拟线程下的请求并发闸门")
class RequestConcurrencyFilterTest {

    @Test
    @DisplayName("超出并发上限的请求等待前一个请求释放许可后再进入业务链路")
    void secondRequestWaitsForPermit() throws Exception {
        RequestConcurrencyFilter filter = new RequestConcurrencyFilter(1);
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch secondEntered = new CountDownLatch(1);

        Thread first = new Thread(() -> {
            try {
                filter.doFilter(new MockHttpServletRequest("GET", "/me"), new MockHttpServletResponse(),
                        (req, res) -> {
                            firstEntered.countDown();
                            awaitQuietly(releaseFirst);
                        });
            } catch (Exception e) {
                fail(e);
            }
        });
        first.start();
        assertTrue(firstEntered.await(2, TimeUnit.SECONDS));

        AtomicBoolean secondFinished = new AtomicBoolean(false);
        Thread second = new Thread(() -> {
            try {
                filter.doFilter(new MockHttpServletRequest("GET", "/me"), new MockHttpServletResponse(),
                        (req, res) -> secondEntered.countDown());
                secondFinished.set(true);
            } catch (Exception e) {
                fail(e);
            }
        });
        second.start();
        assertFalse(secondEntered.await(300, TimeUnit.MILLISECONDS), "第二个请求不应绕过并发上限");

        releaseFirst.countDown();
        assertTrue(secondEntered.await(2, TimeUnit.SECONDS), "释放许可后第二个请求应进入业务链路");
        first.join(2000);
        second.join(2000);
        assertTrue(secondFinished.get());
    }

    @Test
    @DisplayName("actuator 健康检查不占用业务并发许可")
    void actuatorIsNotLimited() throws Exception {
        RequestConcurrencyFilter filter = new RequestConcurrencyFilter(1);
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        Thread first = new Thread(() -> {
            try {
                filter.doFilter(new MockHttpServletRequest("GET", "/me"), new MockHttpServletResponse(),
                        (req, res) -> {
                            firstEntered.countDown();
                            awaitQuietly(releaseFirst);
                        });
            } catch (Exception e) {
                fail(e);
            }
        });
        first.start();
        assertTrue(firstEntered.await(2, TimeUnit.SECONDS));

        CountDownLatch actuatorEntered = new CountDownLatch(1);
        filter.doFilter(new MockHttpServletRequest("GET", "/actuator/health"), new MockHttpServletResponse(),
                (req, res) -> actuatorEntered.countDown());
        assertTrue(actuatorEntered.await(500, TimeUnit.MILLISECONDS));

        releaseFirst.countDown();
        first.join(2000);
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
