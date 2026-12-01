package com.clouddisk.common.sigv4;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.util.Collections;
import java.util.Enumeration;

/**
 * 把验签得到的用户身份盖到 {@code X-User-Id} 上。
 *
 * <p>控制器一行都不用改：它们读的还是同一个头。客户端自己带的同名头会被覆盖。
 */
public class UserIdRequestWrapper extends HttpServletRequestWrapper {

    public static final String USER_ID_HEADER = "X-User-Id";

    private final String userId;

    public UserIdRequestWrapper(HttpServletRequest request, Long userId) {
        super(request);
        this.userId = String.valueOf(userId);
    }

    @Override
    public String getHeader(String name) {
        if (USER_ID_HEADER.equalsIgnoreCase(name)) {
            return userId;
        }
        return super.getHeader(name);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
        if (USER_ID_HEADER.equalsIgnoreCase(name)) {
            return Collections.enumeration(Collections.singletonList(userId));
        }
        return super.getHeaders(name);
    }
}
