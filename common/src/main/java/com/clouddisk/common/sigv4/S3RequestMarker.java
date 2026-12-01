package com.clouddisk.common.sigv4;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 标记「这条请求是机器客户端用 SigV4 发来的」。
 *
 * <p>同一批 URL 还要继续服务 JWT 前端，响应语义不能一刀切改成 S3 的，
 * 所以下游按这个标记分支：SigV4 请求回 S3 的状态码与 XML，JWT 请求保持原样。
 */
public final class S3RequestMarker {

    public static final String ATTRIBUTE = "clouddisk.s3.request";

    private S3RequestMarker() {
    }

    public static boolean isS3(HttpServletRequest request) {
        return request != null && request.getAttribute(ATTRIBUTE) != null;
    }
}
