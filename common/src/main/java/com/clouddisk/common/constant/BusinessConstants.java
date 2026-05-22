package com.clouddisk.common.constant;

/**
 * 业务常量 — 默认值、限制值
 */
public final class BusinessConstants {

    private BusinessConstants() {}

    /** 默认 Region */
    public static final String DEFAULT_REGION = "us-east-1";

    /** 分享链接默认有效期（分钟）= 24 小时 */
    public static final long DEFAULT_SHARE_EXPIRE_MINUTES = 1440;

    /** 回收站自动清理天数 */
    public static final int RECYCLE_RETENTION_DAYS = 30;

    /** ListObjectsV2 默认 max-keys */
    public static final int DEFAULT_MAX_KEYS = 1000;
}
