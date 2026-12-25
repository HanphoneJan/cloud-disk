# AGENTS.md

Guidance for coding agents (Claude Code, Codex, Cursor, OpenCode, …) working in this
repository. Nothing here is tool-specific: read the code and the linked docs before trusting
a summary.

## Build & Run

```bash
# 首次配置：自动检测本机 IP 写入 .env（MinIO 预签名 URL 使用）
make config

# 编译（Makefile 自动加载 .env 中的 JAVA_HOME，均先 clean 再编译）
make package        # mvn clean package（含测试）
make package-fast   # mvn clean package -DskipTests（跳过测试）
make test           # mvn clean test
mvn -o test         # 离线跑全部单测（当前 148 项）
make clean          # mvn clean

# 初次启动全部服务
docker compose up -d

# 查看状态
docker compose ps

# 查看日志
docker compose logs -f gateway
docker compose logs -f object-storage
docker compose logs -f object-metadata

# 验证网关可用
curl -s -w "\nHTTP:%{http_code}" -X POST http://localhost:38080/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"123456"}'
```

### 启动依赖链

`depends_on` 条件确保以下启动顺序（配置在 docker-compose.yml 中）：

```
MySQL (healthy) ──→ MySQL 主从复制 init (exit 0) ──→ gateway
                ──→ XXL-Job Admin                      → object-storage
Nacos (healthy) ──────────────────────────────────→ gateway
Redis 6节点 (healthy) ──→ Redis Cluster init (exit 0) ──→ gateway
                                                         → object-storage
                                                         → object-metadata
```

业务服务在 **Nacos healthy + Redis Cluster init 成功 + MySQL 主从复制 init 成功** 之后才会启动。

> **ShardingSphere 读写分离依赖主从复制**：object-storage、object-metadata 配置了读写分离（写 master + 读 slave round-robin）；gateway 不连 MySQL，但它也挂着复制初始化条件。如果复制未初始化或已断开，**写入会成功但读取返回旧数据或空结果**（现象：创建/登录成功但 list/head 返回 404 或空数据）。

### 重启操作（按场景选择）

#### 场景一：仅重启业务服务（代码变更后）

```bash
# 1. 编译
make package-fast

# 2a. 重建镜像 + 重建容器（需要 Docker Hub 连通）
docker compose build gateway object-storage object-metadata
docker compose up -d --force-recreate gateway object-storage object-metadata

# 2b. Docker Hub 不可达时的替代方案（docker cp 直传 JAR）
docker cp gateway/target/gateway-1.0.0-SNAPSHOT.jar cloud-disk-gateway:/app/app.jar
docker cp object-storage/target/object-storage-1.0.0-SNAPSHOT.jar cloud-disk-object-storage:/app/app.jar
docker cp object-metadata/target/object-metadata-1.0.0-SNAPSHOT.jar cloud-disk-object-metadata:/app/app.jar
docker compose up -d --force-recreate gateway object-storage object-metadata

# 3. 验证
docker compose ps
curl -s -w "\nHTTP:%{http_code}" -X POST http://localhost:38080/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"123456"}'
```

> **注意**：如果只改了 `common/` 模块，三个业务服务都必须重建（都依赖 common）。

#### 场景二：完整重启（docker compose down → up）

```bash
# ⚠️ docker compose down 会删除网络 → 新网络子网可能变化
#    Redis Cluster 持久化卷存有旧 IP → cluster 不可用
#    因此 down/up 必须同时清除全部 Redis 数据卷！

# 1. 停掉所有
docker compose down

# 2. 清除 Redis Cluster 数据卷（必须！）
docker volume rm cloud-disk_redis_7000_data cloud-disk_redis_7001_data \
                cloud-disk_redis_7002_data cloud-disk_redis_7003_data \
                cloud-disk_redis_7004_data cloud-disk_redis_7005_data

# 3. 如有代码变更，重新编译
make package-fast
docker compose build

# 4. 启动
docker compose up -d
```

#### 场景三：快速停启（推荐日常使用）

```bash
# stop/start 保留网络和卷，IP 不变，Redis Cluster 不受影响
docker compose stop
docker compose start
```

这是最安全的方式，**不会触发 Redis Cluster IP 失效**。

#### 场景四：仅重启单个服务

```bash
# 无代码变更
docker compose restart gateway

# 有代码变更（--no-deps 不重启依赖服务）
make package-fast -pl common,gateway     # 只编译 common + gateway
docker compose build gateway
docker compose up -d --no-deps gateway
```

### 故障速查

| 现象 | 原因 | 解决 |
|------|------|------|
| 业务服务反复崩溃 (OOM Killed) | mem_limit 低于 JVM 实际占用（堆+堆外） | 调高对应服务 `mem_limit`，当前 16GB 机器配置已优化 |
| `Not all slots covered` | 业务服务在 Redis Cluster 初始化完成前启动 | 确保 `redis-cluster-init` 条件满足后再启（已配置 depends_on） |
| `UnknownHostException: nacos` | 容器未加入 Docker 网络 | `docker compose up -d --force-recreate <service>` |
| Redis Cluster 节点连接失败 | `docker compose down` 后子网变化 | 删除所有 6 个 `redis_*_data` 卷后重新初始化 |
| 端口 38080 被占用 | 残留 JMeter 进程 | `pkill -f ApacheJMeter.jar` |
| `docker compose build` 失败 | Docker Hub 不可达 | 使用 `docker cp` 直接部署 JAR：`docker cp target/*.jar <container>:/app/app.jar && docker compose restart <service>` |
| 登录返回 500 | 密码错误 | admin 密码是 `123456`（见 sql/init.sql），非 admin123 |
| Actuator 健康端点无响应 | 查看对应容器日志与端口 | 三个服务都提供 `/actuator/health`；`/actuator` 免鉴权放行，仅用于存活/指标检查 |
| `make` 报 error 127 | Makefile 中 `source` 是 bash 内建命令 | Makefile 已配置 `SHELL := /bin/bash` |
| JMeter 报告生成: "Begin size 1 != fixed size 5" | JMeter < 5.5 + JDK 17+ 不兼容 (JMeter Bug #65838) | 升级 JMeter 到 5.6.3+ |
| JMeter setUp-Login token 不生效 (全 401) | SetupThreadGroup 缺少 `<elementProp name="ThreadGroup.main_controller">`，JMeter 5.6.3 严格要求 | 在 setUp ThreadGroup 中添加 LoopController 子元素 |
| JMeter duration 不生效 (测试无限运行) | `ThreadGroup.duration` 需要 `ThreadGroup.scheduler=true` 才会激活 | 在 ThreadGroup 中添加 `<boolProp name="ThreadGroup.scheduler">true</boolProp>` |
| JMeter 进程测试完成后不退出 | HTTP 请求超时导致线程挂死 (server 被压垮时) | 添加 `-Jhttpsampler.connect_timeout=10000 -Jhttpsampler.response_timeout=60000` |
| Gateway 被 JMeter spike 测试打挂 | AuthFilter 中 `redissonClient.getBucket().isExists()` 是**同步阻塞调用**，在 Netty event loop 线程上执行会耗尽所有 worker → 永久死锁 | 改用 `RedissonReactiveClient`（返回 `Mono<Boolean>`），确保 Redis 操作非阻塞 |
| Gateway spike 测试恢复阶段全 408 | 2,000 线程的 HTTP 连接未释放，proxy 连接池耗尽 | 增加 `spring.cloud.gateway.httpclient.pool.max-connections` 至 4000，降低 `max-idle-time` 至 15s |
| JMeter spike 测试后进程挂死 | `httpsampler.response_timeout` 仅在 JMX 中设置才生效，`-J` 命令行参数不传递到 sampler | 在所有 JMX 中添加 `<ConfigTestElement>` HTTP Request Defaults 并设置 `connect_timeout=10000` `response_timeout=60000` |
| 写操作成功但读返回 404/空数据 | MySQL 主从复制未初始化或已断开，ShardingSphere 读写分离将读路由到 slave 但 slave 无数据 | 见下方「MySQL 主从复制诊断与修复」 |
| `mysql-replication-init` 容器不存在 | 该容器为 `restart: "no"` 一次性容器，运行完毕即被清理；若从未运行或启动时被跳过 | `docker compose run --rm mysql-replication-init` 手动执行 |
| 复制初始化失败: `Authentication requires secure connection` | MySQL 8.0 默认 `caching_sha2_password` 要求 SSL，复制通道未配置 SSL | `scripts/init-replication.sh` 已修复为 `WITH mysql_native_password`；手动修复见下方 |
| 上传对象返回 500 `MinIO putObject failed: unexpected EOF` | MinIO Java SDK 8.5.15 的 PartReader 间歇性读取 InputStream 失败，可能与对象存储服务的 JDBC 连接池状态或 MinIO SDK 内部连接复用有关 | 重启 MinIO + object-storage：`docker compose restart minio object-storage`；若持续发生，检查 MinIO 容器磁盘空间和 object-storage JDBC 数据源连接 |

### MySQL 主从复制诊断

ShardingSphere 读写分离：写 master + 读 slave round_robin。若复制失效，写成功但读返回空/404。

```bash
# 检查复制状态
docker exec cloud-disk-mysql-slave mysql -uroot -proot123 \
  -e "SHOW REPLICA STATUS\G" 2>&1 | grep -E "Running|Error"
# 期望: Replica_IO_Running: Yes, Replica_SQL_Running: Yes

# 若 SHOW REPLICA STATUS 返回空 → 复制从未配置
docker compose run --rm mysql-replication-init

# 若 IO 线程报 Authentication requires secure connection
docker exec cloud-disk-mysql mysql -uroot -proot123 -e "
  DROP USER IF EXISTS 'repl'@'%';
  CREATE USER 'repl'@'%' IDENTIFIED WITH mysql_native_password BY 'repl123';
  GRANT REPLICATION SLAVE, REPLICATION CLIENT ON *.* TO 'repl'@'%';
  FLUSH PRIVILEGES;
"
docker exec cloud-disk-mysql-slave mysql -uroot -proot123 -e "STOP REPLICA; START REPLICA;"

# 若 slave 数据落后（IO/SQL 都 Yes 但数据量不同）→ 全量同步
docker exec cloud-disk-mysql mysqldump -uroot -proot123 \
  --databases cloud_disk cloud_disk_0 cloud_disk_1 \
  --master-data=2 --single-transaction --no-create-info --replace 2>/dev/null | \
  docker exec -i cloud-disk-mysql-slave mysql -uroot -proot123
docker exec cloud-disk-mysql-slave mysql -uroot -proot123 -e "STOP REPLICA; START REPLICA;"
```

## Architecture

This is a **Spring Cloud Alibaba microservices** project providing an **S3-compatible object storage** API. Java 21, Spring Boot 3.3.7, Spring Cloud 2023.0.3.

### Module topology

```
Client → Gateway (38080) → object-storage (38081)  [data plane: upload/download/multipart]
                          → object-metadata (38082) [control plane: buckets/objects/recycle/sharing]
                          Both register with Nacos (38848)
```

- **`common/`** — Shared DTOs (`Result<T>`), exception hierarchy (`BaseException` + S3ErrorCode enum), `StorageBackend` interface, `RedisKeyConstants`, `HotKeyUtil`.
- **`gateway/`** — Spring Cloud Gateway + Sentinel rate limiting + JWT auth. `AuthFilter` is a `GlobalFilter` (order -100) that validates Bearer tokens, injects `X-User-Id` header, and checks a JWT blacklist in Redis. Excludes `/login`, `/register`, `/logout`, `/health`, `/actuator/*`, `/share/*`. Uses `RedissonReactiveClient` (NOT blocking `RedissonClient`) to avoid deadlocking Netty event loop. Configured with 16 Netty workers, TCP backlog 4096, elastic HTTP client pool (max 4000 connections, 15s idle timeout), 768M container / 384M JVM heap.
- **`object-storage/`** — Data plane. Controllers: `ObjectController` (CRUD, copy) and `MultipartController` (init/upload part/complete/abort/list parts). Services delegate to `StorageBackendFactory` which resolves the correct `StorageBackend` per bucket. ListObjectsV2 is handled by `BucketController` in object-metadata.
- **`object-metadata/`** — Control plane. Manages `BucketInfo`, `ObjectInfo`, `ShareLink`, `UserInfo` via MyBatis-Plus. Consumes RabbitMQ events from object-storage to maintain object indexes.
- **`admin-ui/`** — React 19 + Vite + shadcn/ui admin frontend. Zustand for state management. i18n support (zh/en).

### Key design patterns

**StorageBackend interface** ([common/.../storage/StorageBackend.java](common/src/main/java/com/clouddisk/common/storage/StorageBackend.java)) — Pluggable backends: `MinioStorageBackend`, `LocalStorageBackend`, `OssStorageBackend`. Each bucket has a `storage_type` column (MINIO/LOCAL/OSS). `StorageBackendFactory.getBackend(bucketName)` resolves the type via Redis cache → MySQL fallback.

**HotKeyUtil** ([common/.../util/HotKeyUtil.java](common/src/main/java/com/clouddisk/common/util/HotKeyUtil.java)) — Redis Cluster hot-key sharding: creates 3 hash-tag copies (`{shard:0}:...`, `{shard:1}:...`, `{shard:2}:...`) so reads randomly pick one replica and writes go to all 3. Used for instant-upload hash cache and bucket-storage-type cache; instant hits only reuse the requested key and throttle index-repair events per 5 minutes.

**Outbox pattern** — `ObjectServiceImpl` writes to `outbox_table` (PENDING) then sends via `ObjectEventProducer` to RabbitMQ. `OutboxRetryService` (XXL-Job `outboxRetryHandler`, every 30s) retries failed sends; `outboxDeadCleanupHandler` (every 1h) cleans up expired dead letters. `object-metadata` consumes these events via `ObjectCreatedConsumer` to maintain `object_info` indexes.

**UUID v7** — Multipart upload IDs are time-ordered UUID v7, avoiding B+tree index page splits.

**Soft delete** — Object states: `NORMAL → RECYCLED → DELETED` (30-day recycle record). `DeleteObject` already removes the bytes before the event marks the row RECYCLED; restore only flips `object_info.status` back to NORMAL, so the file is not restored. `RecycleServiceImpl.cleanExpiredObjects()` runs daily at 3am (XXL-Job `recycleCleanupHandler`), marks expired RECYCLED rows as DELETED, calls object-storage DELETE again, then deletes DB records.

### Redis key schema

All keys defined in [RedisKeyConstants](common/src/main/java/com/clouddisk/common/constant/RedisKeyConstants.java):
- `upload:hash:{bucket}:{md5}:{size}` — Instant upload cache, HotKeyUtil sharded (365-day TTL); requires same bucket + same object key
- `upload:index-repair:{bucket}:{md5}:{size}` — 5-minute throttle for instant-hit index event repair
- `parts:{uploadId}` — Multipart upload part state, Redis Hash (24h TTL)
- `bucket:storage:{bucketName}` — Bucket → storage type mapping, HotKeyUtil sharded (1h TTL)
- `buckets:list:{userId}` — Bucket list cache (deleted on create; no reader/writer path)
- `object:info:{bucketName}:{objectKey}` — Object metadata cache (cleared on update)
- `jwt:blacklist:{token}` — Revoked JWT tokens (TTL = remaining token lifetime)

### Authentication model

- Browser/admin-ui: JWT at the gateway (`AuthFilter`, order -100) → gateway injects `X-User-Id`.
- Machine clients (`aws-cli`/boto3/rclone): S3 SigV4, verified **inside** `object-storage` and
  `object-metadata` by `common`'s `SigV4AuthFilter`; the gateway skips JWT for
  `Authorization: AWS4-HMAC-SHA256 …` or a full `X-Amz-Algorithm` presign query and must
  `PreserveHostHeader` (the signature covers Host).
- AK/SK live in `access_key` (SK AES-GCM encrypted, `S3_KEY_ENCRYPTION_SECRET`); issued via
  `POST /api/access-keys`. Both services check `bucket_info.owner_user_id` (storage:
  `BucketOwnerFilter`, metadata: `BucketOwnershipGuard`).
- Design notes and the compatibility matrix: `docs/s3-sigv4.md`; smoke test:
  `scripts/s3/smoke.py`.

### Running the stack: check memory first

This host has 15GB RAM and the everyday containers (judge, qdrant, postgres) already take
~10GB. A full `docker compose up` is 16 containers and needs roughly **3–4GB** more.
Before starting anything, run `free -g`:

- `available >= 5GB` → full stack is OK.
- `3–5GB` → start only the minimum set (mysql, mysql-slave, replication-init,
  redis-7000…7005, cluster-init, rabbitmq, minio, nacos, gateway, object-storage,
  object-metadata) and skip sentinel / xxl-job / admin-ui.
- `< 3GB` → do not start it; run unit tests instead.

Swap is usually nearly full on this machine (`free -g` shows swap used), so it is not a
safety net. Two more things that bite after `docker compose down`:

- **Redis volumes keep stale container IPs** in `nodes.conf`; the cluster comes up `fail`.
  Delete `cloud-disk_redis_700{0..5}_data` before the next `up` (the docs already say this).
- **Rebuilding app images needs Docker Hub**, which is unreachable here. To ship a new jar
  into the existing image offline: `docker create` → `docker cp <module>/target/*.jar
  /app/app.jar` → `docker commit` → `docker compose up -d --no-build --force-recreate`.

### Configuration

- `.env` at repo root sets `JAVA_HOME` (never committed; `.env.example` is the template)
- Each module has its own `application.yml`; there is no `spring.profiles.active` switch
- Service discovery via Nacos; all services read `NACOS_SERVER` env var (defaults to `localhost:38848`)
- Sentinel rules loaded from Nacos config `sentinel-rules.json`; hardcoded defaults are the baseline and Nacos rules **override them per resource name** (never wholesale, so a stale config can't wipe protection). **Rule resource names are gateway route ids** (`object-storage-write`, `multipart-uploads`, `object-storage-get`, `list-objects`), not URL paths — a mismatch is silent (the rule just never fires), so `GatewayConfig` warns at startup (`matches no route id`) when a rule matches no declared route.
- **Web stack split is deliberate**: `gateway` is WebFlux/Reactor Netty and must never do blocking calls on the event loop; `object-storage` and `object-metadata` stay on Spring MVC (blocking) because MinIO/OSS SDK, MyBatis-Plus, ShardingSphere-JDBC, Redisson and Spring AMQP are blocking APIs — WebFlux would only wrap them in `boundedElastic`. Both backend services enable virtual threads (`spring.threads.virtual.enabled: true`). On `object-metadata` the real concurrency ceiling is Hikari (`maximumPoolSize = 10` per data source in `ShardingSphereConfig`), and XXL-Job executors keep their own platform threads. **Virtual threads remove Tomcat's 200-thread cap, so `object-metadata` has `RequestConcurrencyFilter`** (`clouddisk.servlet.max-concurrent-requests` / `MAX_CONCURRENT_REQUESTS`, default 500, actuator excluded): without it 500-thread mixed / 2000-thread spike tests OOM'd with `Xmx256m`. Metadata now runs in a 768M container with `-Xms256m -Xmx512m` (`docker-compose.yml` and `dual/docker-compose.b.yml`); the other backend services are unchanged.
- **Internal HTTP calls** (`object-metadata` → `object-storage`): `RestTemplateConfig` uses `SimpleClientHttpRequestFactory` with connect/read timeouts from `clouddisk.internal-http.*` (defaults 1000/10000 ms, env `INTERNAL_HTTP_CONNECT_TIMEOUT_MS` / `INTERNAL_HTTP_READ_TIMEOUT_MS`) plus the `X-Internal-Token` interceptor. `permanentDelete` calls single `DELETE /{bucket}/{key}`; `emptyRecycleBin` and `cleanExpiredObjects` call batch `POST /{bucket}?delete` in chunks of 100 keys. Batch delete returns per-key `DeleteResult` (`deleted` + `errors`) from `StorageBackend.removeObjects`; only deleted keys get `OBJECT_DELETED` events and index rows removed, failed keys keep the `RECYCLED` row for the next run. Both single and batch treat 404 as already missing; other errors / timeouts keep rows. **Jackson XML is on the classpath** (`jackson-dataformat-xml` for S3 XML), so Spring picks the XML converter before JSON: the metadata batch request must set `Content-Type`/`Accept: application/json` (`HttpEntity`) and `ObjectController` must return `ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)` for the non-S3 response — otherwise the call silently becomes XML and the parsed `Deleted`/`Errors` are empty.

### Infrastructure (Docker Compose)

Most published ports are offset +30000 from defaults (Redis starts at 37000, XXL-Job uses 39080). MySQL master/slave with replication init script. Redis 7 Cluster (6 nodes: 3 master + 3 replica). MinIO, RabbitMQ, Nacos, Sentinel Dashboard, XXL-Job Admin.

Key resource allocations (from docker-compose.yml):
- **gateway**: 768M container, JVM `-Xms256m -Xmx384m`, Netty workers=16, TCP backlog=4096
- **object-storage**: 512M, JVM `-Xms128m -Xmx256m`
- **object-metadata**: 768M, JVM `-Xms256m -Xmx512m`（虚拟线程 + 并发闸门，见 Configuration）

### Benchmarks

- Run `benchmark/scripts/prepare.sh` before any suite: it seeds `test-benchmark/1..50.bin`
  (the baseline HEAD) and the hotkey reference file. Without it, baseline HEAD samplers 404.
- Instant-upload samplers must send `x-cloud-disk-md5`; otherwise the server takes the normal
  write path (201) and the "instant" assertion never passes. 03/06 set it via `__digest`.
- JMeter's `Equals` with several patterns is AND, not OR. Use a single regex pattern with
  `Matches` (`20[01]`) for "either" assertions — 03 does this now.
- The spike test deliberately excludes `/login`: 2000 concurrent bcrypt verifications
  measure CPU, not the gateway. Login capacity is covered by `02-auth` (100 concurrent).
- Spike p50 of seconds at 2000 threads is DB queueing in metadata (≈200 req/s), not a
  gateway regression; what matters is 0×5xx and the instant recovery phase.

### Tests

每个模块的单元测试都在 `src/test/java`，`mvn -o test` 148 项：

- `gateway` — `AuthFilterTest` 钉住 JWT/SigV4 分流，尤其是「只带 `X-Amz-Signature` 不能绕过鉴权」。
- `common` — SigV4 验签（向量来自 botocore，不是自签自验）、验签过滤器、SK 加解密。
- `object-storage` — 归属过滤器与缓存、AK 查询、S3 XML 请求解析、S3 响应语义（错误/复制/分片）、秒传与事件发布。
- `object-metadata` — Bucket 归属校验、Access Key 签发/吊销、SK 不外泄、回收站归属校验与分享归属校验、索引消费者状态恢复。

端到端另跑 `scripts/s3/smoke.py` / `negative.py`（见 `docs/s3-sigv4.md`），单测不替代它。

### Two production gotchas

- **Sentinel's default block handler is broken on Spring 6.1.** `sentinel-spring-cloud-gateway-adapter` 1.8.6 calls `ServerResponse.status(HttpStatus)`, which no longer exists → a rate-limited request becomes 500 instead of 429. `gateway/application.yml` therefore sets `spring.cloud.sentinel.scg.fallback` (mode `response`, status 429). Don't delete it to "simplify" the config.
- **Existing MySQL volumes are missing columns that `sql/init.sql` gained later**, because the init scripts only run on an empty volume. Two known ones: `access_key` (whole table) and `share_link.user_id`. Symptoms are 500s from `/api/access-keys` and every share endpoint (`Unknown column 'user_id'`). Apply the DDL from `docs/s3-sigv4.md` / `sql/init.sql` and restart `object-metadata` — ShardingSphere caches table metadata, so an `ALTER` alone is not enough.

### Database

- Main schema: `sql/init.sql` — `user_info`, `bucket_info`, `object_info`, `multipart_upload`, `outbox_table`, `share_link`, `access_key`（机器客户端的 AK/SK；已有库需要手工补建，见 `docs/s3-sigv4.md`）
- Sharding schema: `sql/init-shard.sql` — 在 master 上创建 `cloud_disk_0` + `cloud_disk_1` 分库，通过 MySQL replication 同步到 slave。ShardingSphere 5.5 运行时配置在 `ShardingSphereConfig` 的 Java Config 里（不在 `application.yml`）：object_info 按 `bucket_id % 2` 分片，每个分片独立读写分离（主库写 + 从库读 ROUND_ROBIN），其余表共用一组读写分离
- MyBatis-Plus `@TableId(type = IdType.AUTO)` uses database auto-increment IDs
- `MyMetaObjectHandler` auto-fills `createdAt`/`updatedAt` (DB: `created_at`/`updated_at`) via MyBatis-Plus
