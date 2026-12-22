package com.clouddisk.common.constant;

/**
 * Redis Key 常量 — 统一管理所有 Redis key 前缀和过期时间
 */
public final class RedisKeyConstants {

    private RedisKeyConstants() {}

    /** 秒传 MD5 缓存 — Hash → objectKey */
    public static final String KEY_UPLOAD_HASH = "upload:hash:";

    /** 秒传命中补发索引事件的节流标记 */
    public static final String KEY_UPLOAD_INDEX_REPAIR = "upload:index-repair:";

    /** 分片上传状态 — Map<partNumber, etag|size> */
    public static final String KEY_PARTS = "parts:";

    /** Bucket 列表缓存 — 按用户 */
    public static final String KEY_BUCKETS_LIST = "buckets:list:";

    /** 对象元数据缓存 — 按 bucket:objectKey */
    public static final String KEY_OBJECT_INFO = "object:info:";

    /** 秒传缓存过期天数 */
    public static final int UPLOAD_HASH_TTL_DAYS = 365;

    /** Bucket 存储类型缓存 */
    public static final String KEY_BUCKET_STORAGE = "bucket:storage:";

    /** 分片上传过期小时数 */
    public static final int UPLOAD_EXPIRE_HOURS = 24;

    /** Bucket 存储类型缓存过期小时数 */
    public static final int BUCKET_STORAGE_TTL_HOURS = 1;

    /** JWT 黑名单 — token → "1"，过期时间取 token 剩余有效期 */
    public static final String KEY_JWT_BLACKLIST = "jwt:blacklist:";
}
