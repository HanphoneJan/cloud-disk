package com.clouddisk.common.util;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Redis Cluster 热点 Key 打散工具
 *
 * <p>原理：为热点 key 生成 N 个副本，每个副本使用不同的 hash tag ({shard:N})，
 * Redis Cluster 会根据 hash tag 将这些副本分散到不同的 slot/节点上。
 *
 * <p>读取时随机选一个副本（分散读压力），写入时写所有副本（保证一致性）。
 *
 * <pre>
 * 示例：
 *   upload:hash:abc123:1024
 *   → {shard:0}:upload:hash:abc123:1024   (slot X, node A)
 *   → {shard:1}:upload:hash:abc123:1024   (slot Y, node B)
 *   → {shard:2}:upload:hash:abc123:1024   (slot Z, node C)
 * </pre>
 */
public final class HotKeyUtil {

    private HotKeyUtil() {}

    /** 热点 key 副本数 */
    private static final int SHARD_COUNT = 3;

    /** hash tag 前缀 */
    private static final String[] SHARD_TAGS = new String[SHARD_COUNT];

    static {
        for (int i = 0; i < SHARD_COUNT; i++) {
            SHARD_TAGS[i] = "{shard:" + i + "}:";
        }
    }

    /**
     * 为热点 key 写入时生成所有副本 key。
     * 调用方应对每个副本 key 执行相同的写入操作。
     *
     * @param baseKey 原始 key（如 "upload:hash:abc123:1024"）
     * @return N 个带 hash tag 的副本 key
     */
    public static String[] hotKeysForWrite(String baseKey) {
        String[] keys = new String[SHARD_COUNT];
        for (int i = 0; i < SHARD_COUNT; i++) {
            keys[i] = SHARD_TAGS[i] + baseKey;
        }
        return keys;
    }

    /**
     * 为热点 key 读取时随机选一个副本 key，实现读负载分散。
     *
     * @param baseKey 原始 key
     * @return 随机选中的一个副本 key
     */
    public static String hotKeyForRead(String baseKey) {
        int idx = ThreadLocalRandom.current().nextInt(SHARD_COUNT);
        return SHARD_TAGS[idx] + baseKey;
    }

    /**
     * 返回副本数量。
     */
    public static int getShardCount() {
        return SHARD_COUNT;
    }
}
