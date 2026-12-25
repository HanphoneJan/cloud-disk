# cloud-disk 面试准备指南

> 帮你在面试中清晰、自信地介绍这个项目。每个话题准备 2-3 分钟的讲述深度。

---

## 一句话概括

**cloud-disk 是一个 S3 兼容的分布式对象存储服务**，基于 Spring Cloud Alibaba 微服务架构，支持多存储后端（MinIO/本地/OSS），具备秒传、分片上传、回收站等完整对象存储能力，通过了 9 项 JMeter 基准测试验证。

---

## 1. 项目定调

### 面试官问「介绍一下这个项目」

按以下结构回答（约 90 秒）：

1. **是什么**（15s）：S3 兼容的对象存储微服务，类似一个轻量版 AWS S3
2. **架构**（30s）：控制面/数据面分离 → Gateway 统一入口 → object-storage 管数据、object-metadata 管元数据 → Nacos 注册发现 → RabbitMQ 解耦两层
3. **技术栈**（15s）：Java 21 + Spring Boot 3.3 + Spring Cloud Gateway + Redis 7 Cluster + MinIO + MySQL
4. **核心亮点**（30s）：多存储后端策略模式、秒传 O(1) 去重、分片上传 UUID v7、Outbox 最终一致性、全链路非阻塞 Gateway（重点提）

### 一句话卖点

> 「这个项目最大的挑战是让 Gateway 在 2,000 并发连接下不崩溃，我通过排查发现了 AuthFilter 中一个同步阻塞的 Redis 调用阻塞了 Netty event loop，改成响应式之后尖峰测试从 32.6% 错误率降到 0%。」

---

## 2. 架构深度

### 2.1 为什么控制面和数据面分离？

- **数据面**（object-storage）：IO 密集型，需要大内存做文件缓冲，与 MinIO/本地文件系统交互
- **控制面**（object-metadata）：CPU 密集型，处理元数据索引、权限、分享链接
- **解耦方式**：数据面写 MinIO 后通过 Outbox + RabbitMQ 异步通知控制面更新 object_info 索引

**面试金句**：「读/写分离不只是数据库层面的，微服务层面也做 IO/CPU 的职责分离。」

### 2.2 Gateway 路由设计

所有请求经 Gateway (38080) 根据路径和方法路由：

| 路由规则 | 目标服务 | 示例 |
|---------|---------|------|
| `/login`, `/me`, `/api/**` | object-metadata | 认证 + 用户 API |
| `GET /` | object-metadata | 列举 Bucket |
| `PUT/DELETE/HEAD /{bucket}` | object-metadata | Bucket 管理 |
| `GET/HEAD /{bucket}/{key}` | object-storage | 下载对象 |
| `PUT /{bucket}/{key}` | object-storage | 上传对象 |
| `?uploads` 参数 | object-storage | 分片上传操作 |

### 2.3 全链路非阻塞（面试重点）

**问题**：Gateway 基于 Reactor Netty，使用少量 event loop 线程处理数万连接。任何同步阻塞调用都会让整个 event loop 停滞。

**排查过程**：
1. 尖峰测试（2,000 并发）时 Gateway 永久死锁，容器存活但 HTTP 端口不响应
2. 怀疑内存不足 → 升到 768M 仍死锁 → 排除内存问题
3. 检查 AuthFilter 源码 → `redissonClient.getBucket().isExists()` 是**同步阻塞**调用
4. 2,000 个请求同时在此阻塞 → 16 个 Netty worker 全部卡死 → 死锁

**修复**：改用 `RedissonReactiveClient`，返回 `Mono<Boolean>` 融入响应式管道：

```java
// 修复前（阻塞）
RBucket<String> bucket = redissonClient.getBucket(blacklistKey);
if (bucket.isExists()) { ... }  // ← 阻塞 Netty worker

// 修复后（非阻塞）
return redissonClient.getBucket(blacklistKey)
    .isExists()                     // 返回 Mono<Boolean>
    .flatMap(exists -> exists ? reject() : proceed());
```

**结果**：0 错误。2026-12 重跑（尖峰已去掉登录）13,221 个采样 0 错误，恢复段 P50 2ms / 22ms。

---

## 3. 关键设计决策

### 3.1 多存储后端（策略模式）

```
StorageBackend (接口)
  ├── MinioStorageBackend     ← MinIO 对象存储
  ├── LocalStorageBackend     ← 本地文件系统
  └── OssStorageBackend       ← 阿里云 OSS

StorageBackendFactory.getBackend(bucketName)
  → Redis 缓存（1h TTL）
  → MySQL bucket_info.storage_type
  → 返回对应 Backend 实例
```

**为什么这样设计**：每个 Bucket 独立选择存储类型，用户对存储位置有完全控制权。通过 Factory 解耦，新增存储后端只需实现接口，零改动现有代码。

### 3.2 秒传机制

```
1. 客户端计算文件 MD5 → PUT /bucket/key + Header: x-cloud-disk-md5
2. 服务端构造 Redis Key: upload:hash:{bucket}:{md5}:{size}
3. GET 命中且缓存 objectKey 与请求 key 相同 → 验证存储对象仍存在 → 返回 instant=true
4. 命中时按 5 分钟节流补发索引事件；未命中或 key 不一致 → 正常上传（201 instant=false）并写 Redis（365 天 TTL）
```

### 3.3 分片上传 (UUID v7)

```
Init (UUID v7) → UploadPart × N (Redis parts:{uploadId}) → Complete (合并)
```

- **UUID v7**：高位时间戳 + 低位随机数，uploadId 近似递增；如果落库，能减少 B+ 树叶分裂（当前 `multipart_upload` 表未使用）
- **Redis 状态**：`HSET parts:{uploadId} {partNumber} "{etag}|{size}"`，24h TTL
- **合并策略**：MinIO 使用 `composeObject`（服务端合并，零流量）、本地用 `FileChannel.transferTo`（零拷贝）
- **安全校验**：Complete 时校验 partNumber 严格升序、etag 是否匹配；不校验分片号连续

### 3.4 Outbox 模式

```
数据面写 MinIO → 同一请求内写 outbox_table (PENDING) → 发 RabbitMQ（无本地事务）
                                                    ↓ 失败
XXL-Job 定时扫描 PENDING (30s) → 重试发送
                                                    ↓ 成功
控制面消费 → UPSERT object_info → 更新 Bucket 使用量
```

**为什么不用分布式事务（Seata）**：对象存储对延迟敏感，2PC 引入两次网络往返。Outbox + XXL-Job 重试把重试移出业务事务；MQ 发送仍在请求内，失败会回滚对象。

### 3.5 软删除

```
NORMAL → RECYCLED（30 天）→ DELETED（物理清理）
```

- 枚举状态字段；列表、分享等查询显式带 `status = NORMAL` 条件，不是自动过滤
- 删除时先 `removeObject`，`restore` 只改状态；恢复后索引可见，字节不会回来
- `@XxlJob("recycleCleanupHandler")` 每天凌晨 3 点清理过期 RECYCLED 记录（标记 DELETED → 删存储文件 → 删行）

### 3.6 Redis Cluster 热点打散 (HotKeyUtil)

**问题**：秒传缓存 Key `upload:hash:{bucket}:{md5}:{size}` 是热点（高频上传同一文件）。Redis Cluster 中单个 hash slot 会被频繁访问，节点 CPU 不均衡。

**方案**：创建 3 个 hash-tag 副本，将同一逻辑 Key 分散到不同 slot：
```
{shard:0}:upload:hash:{bucket}:{md5}:{size}  →  slot A
{shard:1}:upload:hash:{bucket}:{md5}:{size}  →  slot B
{shard:2}:upload:hash:{bucket}:{md5}:{size}  →  slot C
```
读操作随机选一个副本，写操作写全部 3 个副本。3 个 master 节点负载均衡，偏差 <20%。

---

## 4. 基准测试故事

> 这是面试中最有说服力的部分——用数据讲优化故事。

### 4.1 测试套件设计

| 层级 | 测试 | 并发 | 验证点 |
|------|------|------|--------|
| L1 冒烟 | 00-smoke | 1 | 42 个 HTTP 采样端到端 |
| L2 基线 | 01-baseline | 1→50 | P50/P95/P99 延迟曲线 |
| L3 负载 | 02-auth | 500 | JWT 验签 + Redis 黑名单 |
| L3 负载 | 03-upload | 300 | 秒传加速 |
| L3 负载 | 04-multipart | 20 | 分片上传完整流程 |
| L3 负载 | 05-mixed | 500 | 读写分离验证 |
| L4 压力 | 06-hotkey | 1,000 | Redis Cluster 热点均衡 |
| L5 耐久 | 07-soak | 200×30min | 内存泄漏/GC/连接池 |
| **L6 尖峰** | **08-spike** | **10→2000→10** | **极端并发 + 恢复** |

### 4.2 尖峰测试优化故事（讲好这个故事）

**第一轮**：2,000 并发 → 32.6% 错误率，Gateway 崩溃，JMeter 挂死

**诊断**：
- Gateway 384M 内存不够 → 升到 512M，仍有 45.7% 错误
- Gateway 在尖峰后不响应（进程存活但端口不通）→ 发现 Netty event loop 死锁
- 排查 AuthFilter 发现阻塞 Redis 调用

**第二轮**：替换为 Reactive Redisson + 512M → 45.7% 错误，Gateway 存活
**第三轮**：升到 768M + 16 Netty workers + TCP backlog 4096 + HTTP pool 4000 → **0 错误**

| 指标 | 修复前（2026-05） | 修复后（2026-05） |
|------|--------|--------|
| 总请求数 | 5,010 | 9,739 |
| 错误率 | 32.6% | **0%** |
| 稳态 P50 | 5ms | 5ms |
| 尖峰 P95 | 229s | 34.4s |
| 恢复 P50 | 无法恢复 | **3ms** |
| Gateway | 崩溃 | 正常 |

**面试关键点**：这不是单纯的「加内存」——关键是定位到**响应式编程中同步阻塞的隐蔽 bug**，这是很多开发者容易踩的坑。

2026-12 重跑时把 `/login` 从尖峰里拿掉了：2,000 并发登录测到的是 bcrypt 算力（cost 12，206 ms/次，12 核约 58/s），不是网关能力，还会把 P95 顶到网关 30 秒超时变成 503。现在 `08-spike` 只压 `/me` 与列表：13,221 个采样 0 错误，尖峰 P50 5.1 s / 6.6 s（元数据 DB 排队，约 200/s），恢复 P50 2 ms / 22 ms。登录容量单独由 `02-auth` 的 100 并发口径代表（P50 2.16 s）。

---

## 5. 常见面试追问

### Q: 为什么用 Nacos 而不是 Eureka/Consul？

Nacos = 注册中心 + 配置中心，一个组件满足两个需求。Spring Cloud Alibaba 生态原生支持，且 Nacos 支持健康检查更灵活（临时实例 + 持久实例）。

### Q: Sentinel 和 Hystrix 的区别？

Sentinel 支持更细粒度的流控（QPS/线程数/关联/链路），Dashboard 实时监控，规则动态下发不需要重启。Hystrix 已停止维护，Sentinel 是更好的选择。

### Q: 如果数据量达到 10 亿对象，怎么扩展？

1. **object_info 继续分库**：当前已按 `bucket_id % 2` 分两库；再扩到更多库时改 `ShardingSphereConfig` 的路由表达式，并加物理库
2. **Redis Cluster 横向扩展**：加节点 + reshard，HotKeyUtil 保持 3-shard 策略
3. **object-storage 水平扩展**：Nacos 服务发现 + Gateway 负载均衡，无状态可无限扩展
4. **MinIO 扩展**：MinIO 本身支持分布式纠删码模式

### Q: 秒传的 MD5 碰撞怎么办？

1. MD5 + 文件大小联合作为 Key，碰撞概率极低（2^-128）
2. 即使 MD5 碰撞，服务端会二次校验 MinIO 中文件实际存在
3. 如果担心安全性，可替换为 SHA-256（修改 `x-cloud-disk-md5` 头的验证逻辑）

### Q: 如何保证文件不丢失？

1. **MinIO 后端**：纠删码（Erasure Coding），容忍 N/2 块损坏
2. **Outbox 模式**：上传成功后才发事件，失败自动重试
3. **回收站**：只保留 30 天索引记录；字节在删除时已移除，不能当作文件备份
4. **MySQL 主从**：读写分离 + 从库备份

### Q: 你的 Gateway 能处理多少 QPS？

- 尖峰 2,000 并发：13,221 个采样 0 错误；尖峰 P50 5–7 s 是元数据 DB 排队（约 200/s），恢复后 P50 2 ms / 22 ms
- 登录不在尖峰里：100 并发登录 P50 2.16 s，瓶颈是 bcrypt（cost 12），不是 Gateway
- 瓶颈在后端服务（MySQL/MinIO），Gateway 本身不是瓶颈

### Q: 虚拟线程 vs 传统线程池？

虚拟线程由 JVM 管理调度而非 OS，创建成本极低（~1KB vs 1MB 栈）。IO 阻塞时 JVM 自动挂起虚拟线程并复用平台线程。对象存储是典型 IO 密集型场景，虚拟线程消除了线程池调优的复杂性。

本项目的落地：`object-storage` 和 `object-metadata` 都开了 `spring.threads.virtual.enabled: true`，保持 Spring MVC 的直白阻塞写法不变；`gateway` 是 WebFlux/Reactor Netty 事件循环，不适用也不需要。需要补几句实测代价：Java 21 下依赖里的 `synchronized` 仍可能 pin 住载体线程；Tomcat 的虚拟线程执行器**不再限制并发数**，实测 `object-metadata` 在 `-Xmx256m` 下跑 500 线程混合负载、2000 线程尖峰会堆溢出——所以加了 `RequestConcurrencyFilter` 信号量（默认 500，actuator 不排队）并把 metadata 改为 768M 容器 / `-Xms256m -Xmx512m`，改完 2000 线程尖峰 0 错误；并发瓶颈随后落到每个数据源 Hikari `maximumPoolSize=10`，XXL-Job 执行器仍用自己的平台线程池。

### Q: 为什么业务服务不一起改成 WebFlux？

业务服务依赖的是 MinIO/OSS SDK、MyBatis-Plus、ShardingSphere-JDBC、Redisson、Spring AMQP，全部是同步阻塞 API；改成 WebFlux 也只能在 `boundedElastic` 线程池里包着调，拿不到非阻塞收益，还多一套编程模型。所以只有只做路由/鉴权/限流的网关用响应式，业务服务用「Servlet 阻塞写法 + 虚拟线程」。反过来，网关的 Reactor Netty 事件循环绝不能再放同步 Redis 调用——2,000 并发尖峰曾因此把 16 个 worker 全卡死。

### Q: 回收站删除为什么要同步调 `object-storage`，超时和批量删除怎么处理？

- **保留同步**：删除路径需要「存储删成功才删索引行」的强语义，同步拿到结果最直接；失败行保留下一轮重试。全项目只有这一处服务间 HTTP 调用，用 `RestTemplate` + `@LoadBalanced`（实际无 LoadBalancer 依赖，按主机名解析）+ 拦截器统一注入 `X-Internal-Token`，没有引入 Feign/gRPC。
- **超时**：`RestTemplateConfig` 用 `SimpleClientHttpRequestFactory` 显式配置连接 1s / 读取 10s，环境变量 `INTERNAL_HTTP_CONNECT_TIMEOUT_MS` / `INTERNAL_HTTP_READ_TIMEOUT_MS` 可覆盖。默认 `new RestTemplate()` 没有超时，下游卡住会一直占住 Tomcat 或 XXL-Job 线程；超时后异常沿原有失败路径处理（永久删除 500 保留行、清理记 failed、清空跳过）。
- **批量**：永久删除是单对象 `DELETE /{bucket}/{key}`；清空回收站和过期清理按 100 个 key 一片调 `POST /{bucket}?delete`（复用 S3 DeleteObjects 入口，内部令牌放行）。服务端 `StorageBackend.removeObjects` 返回逐 key `DeleteResult`（`deleted` + `errors`），metadata 只删成功 key 的索引行，失败 key 保留 `RECYCLED`；只对成功 key 发 `OBJECT_DELETED`。批量只省往返，不改变逐 key 语义。404 单删/整批都按对象不存在处理，整批超时/5xx 保留该片全部索引行等下一轮重试。
- **JSON 坑**：类路径上有 `jackson-dataformat-xml`（S3 XML 需要），RestTemplate 不显式指定 JSON 时请求和响应都会被 XML 转换器接管；metadata 端批量请求用 `HttpEntity` 明确 `Content-Type`/`Accept: application/json`，对象存储端的非 S3 响应也显式 `application/json`，否则 `Deleted`/`Errors` 解析为空（联调时已复现并修复）。

---

## 6. 面试演示流程建议

### 现场演示（5 分钟以内）

```bash
# 1. 展示项目启动
docker compose ps  # 16 个常驻容器 Up（业务服务没有 healthcheck）

# 2. 展示 API
curl -X POST http://localhost:38080/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"123456"}'
# → 返回 JWT token

# 3. 创建 Bucket + 上传文件 + 下载（默认 302 跳转预签名 URL）
TOKEN="<from-login>"
curl -X PUT http://localhost:38080/demo-bucket -H "Authorization: Bearer $TOKEN"
curl -X PUT http://localhost:38080/demo-bucket/hello.txt \
  -H "Authorization: Bearer $TOKEN" -d "Hello World!"
curl -L -X GET http://localhost:38080/demo-bucket/hello.txt \
  -H "Authorization: Bearer $TOKEN" -o hello.txt

# 4. 展示 Nacos Dashboard（服务注册列表）
# → http://localhost:38848/nacos

# 5. 展示 Sentinel Dashboard（实时 QPS 监控）
# → http://localhost:38858
```

### 架构白板画法（1 分钟）

```
Client → Gateway:38080
           ├→ object-storage:38081 (数据面) → MinIO / Local / OSS
           │    └→ RabbitMQ → object-metadata (事件)
           └→ object-metadata:38082 (控制面) → MySQL + Redis
```

---

## 7. 技术栈速查

| 组件 | 选型 | 版本 |
|------|------|------|
| 语言 | Java | 21 |
| 框架 | Spring Boot | 3.3.7 |
| 微服务 | Spring Cloud | 2023.0.3 |
| 网关 | Spring Cloud Gateway | (Reactor Netty) |
| 注册配置 | Nacos | 2.4.3 |
| 流控 | Sentinel | 1.8.7 |
| 数据库 | MySQL | 8.0.34 |
| ORM | MyBatis-Plus | 3.5.9 |
| 分库分表 | ShardingSphere | 5.5.1 |
| 缓存 | Redis Cluster | 7 (6 节点) |
| Redis 客户端 | Redisson | 3.40.0 |
| 消息队列 | RabbitMQ | 3.13.7 |
| 对象存储 | MinIO | 2025-04 |
| 定时任务 | XXL-Job | 2.4.2 |
| 容器化 | Docker Compose | — |
| 基准测试 | JMeter | 5.6.3 |

---

## 8. 项目文件导航

| 文档 | 内容 |
|------|------|
| [README.md](../README.md) | 项目概述、快速启动、API 示例 |
| [架构总览（站点）](https://docs.hanphone.cn/docs/项目/cloud-disk/架构总览.html) | 架构设计、数据流、数据库设计、设计决策 |
| [docs/deployment.md](deployment.md) | 部署运维、配置参考、健康检查 |
| [docs/development.md](development.md) | 开发环境、调试技巧、编码规范 |
| [benchmark/README.md](../benchmark/README.md) | 基准测试套件说明、验收标准 |
| [AGENTS.md](../AGENTS.md) | 编码助手指南（构建/运行/故障排查） |
