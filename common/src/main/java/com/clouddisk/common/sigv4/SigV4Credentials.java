package com.clouddisk.common.sigv4;

/**
 * 一把 AK/SK 对应的身份。
 *
 * @param accessKey 客户端出示的 Access Key
 * @param secretKey 用于算 HMAC 的 Secret（不能 hash 存储，验签要原文）
 * @param userId    Secret 归属的用户，验签通过后写进 X-User-Id
 */
public record SigV4Credentials(String accessKey, String secretKey, Long userId) {
}
