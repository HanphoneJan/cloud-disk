package com.clouddisk.common.sigv4;

import com.clouddisk.common.enums.S3ErrorCode;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/**
 * S3 形状的错误响应。机器客户端按 XML 解析错误码，给 JSON 它会当成协议错误。
 */
public final class SigV4Errors {

    private SigV4Errors() {
    }

    public static void write(HttpServletResponse response, S3ErrorCode code, String message)
            throws IOException {
        response.setStatus(code.getHttpStatus().value());
        response.setContentType("application/xml;charset=UTF-8");
        response.getWriter().write(xml(code, message));
    }

    public static String xml(S3ErrorCode code, String message) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<Error><Code>" + escape(code.getCode()) + "</Code>"
                + "<Message>" + escape(message == null ? code.getDescription() : message) + "</Message>"
                + "<RequestId>cloud-disk</RequestId>"
                + "</Error>";
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
