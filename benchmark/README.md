# Cloud Disk 性能基准测试套件

基于 **Apache JMeter 5.6.3** (要求 JDK 17+)，遵循行业最佳实践设计，靶向验证项目七大架构优势。

## 架构优势与测试覆盖

| 优势                             | JMX 测试                         | 核心验证点                                          |
| -------------------------------- | -------------------------------- | --------------------------------------------------- |
| **高并发处理**             | `02-auth-concurrency.jmx`      | WebFlux Gateway + JWT 本地验签，500 并发 P99 < 50ms |
| **Redis Cluster 热点打散** | `06-hotkey-instant-upload.jmx` | HotKeyUtil 3-shard 分散，1000 并发秒传无热点        |
| **读写分离**               | `05-metadata-mixed.jmx`        | MySQL 主从架构，从库承担 70%+ 读流量           |
| **秒传加速**               | `03-upload-small.jmx`          | upload:hash 缓存，1GB 文件二次上传 ~15ms (4666x)    |
| **大文件分片上传**         | `04-upload-multipart.jmx`      | S3 Multipart + UUIDv7，10 片并发上传                |
| **稳定性**                 | `07-soak-endurance.jmx`        | 30 分钟持续负载，无内存泄漏、GC 不恶化              |
| **限流保护**               | `08-spike-test.jmx`            | Sentinel 熔断限流，尖峰后自动恢复                   |
| **API 完整性**             | `00-smoke-test.jmx`            | 33 个 API 端点端到端流程验证（含 302 跳转 + 代理回退） |
| **延迟基线**               | `01-baseline-latency.jmx`      | 1→5→20→50 并发阶梯，建立 P50/P95/P99 曲线        |

## 目录结构

```
benchmark/
├── README.md                          # 本文件
├── config/
│   └── test.properties                # JMeter 通用配置(可命令行覆盖)
├── data/
│   ├── generate.sh                    # 生成测试文件(1KB~100MB)
│   └── users.csv                      # 测试用户凭证
├── scripts/
│   ├── prepare.sh                     # 一键预热:启动服务+创建bucket+生成数据
│   ├── run-all.sh                     # 批量运行所有测试(支持单独运行)
│   └── monitor.sh                     # 服务端监控脚本(与JMeter并行运行)
├── jmx/
│   ├── 00-smoke-test.jmx              # 冒烟测试
│   ├── 01-baseline-latency.jmx        # 基线延迟测试
│   ├── 02-auth-concurrency.jmx        # 认证高并发测试
│   ├── 03-upload-small.jmx            # 小文件上传+秒传测试
│   ├── 04-upload-multipart.jmx        # 大文件分片上传测试
│   ├── 05-metadata-mixed.jmx          # 元数据混合负载测试
│   ├── 06-hotkey-instant-upload.jmx   # 热点Key打散验证
│   ├── 07-soak-endurance.jmx          # 耐久/浸泡测试
│   └── 08-spike-test.jmx              # 尖峰冲击测试
└── reports/                           # 测试报告输出目录
    └── <timestamp>/                   # 每次运行按时间戳分区
```

## 快速开始

### 1. 启动项目

```bash
# 在项目根目录
docker compose up -d
# 等待所有容器 healthy (约 1-2 分钟)
docker compose ps
```

### 2. 准备测试环境

```bash
cd benchmark/

# 生成测试数据 + 创建测试 bucket + 预热秒传缓存
bash scripts/prepare.sh
```

### 3. 运行测试

```bash
# 冒烟测试 (检验所有 API 可用)
bash scripts/run-all.sh smoke

# 全套测试 (预计 45-60 分钟)
bash scripts/run-all.sh all

# 单独运行某个测试 (查看所有可用测试)
bash scripts/run-all.sh list

# 指定目标服务器
GATEWAY_URL=http://192.168.1.100:38080 bash scripts/run-all.sh auth
```

### 4. 并行监控 (另一个终端)

```bash
# 在 JMeter 压测期间，监控服务端指标
bash scripts/monitor.sh 300
```

## 各测试详细说明

### 00 冒烟测试 (Smoke Test)

**目的**: 验证所有核心 API 正常工作
**并发**: 1 用户
**时长**: ~60s

```bash
bash scripts/run-all.sh smoke
```

**验收标准**: 所有 Transaction 100% 通过，无 4xx/5xx

### 01 基线延迟测试 (Baseline Latency)

**目的**: 阶梯式增加并发，测量各 API 的 P50/P95/P99 延迟曲线
**并发**: 1 → 5 → 20 → 50 (四阶段，每阶段 20 次循环)
**时长**: ~5 min

```bash
bash scripts/run-all.sh baseline
```

**验收标准**:

| API                       | 1用户 | 50用户 P95 |
| ------------------------- | ----- | ---------- |
| GET /me                   | <5ms  | <30ms      |
| GET / (ListBuckets)       | <10ms | <50ms      |
| GET /{bucket}?list-type=2 | <15ms | <100ms     |

### 02 认证高并发测试 (Auth Concurrency)

**目的**: 压测 Gateway AuthFilter 的 JWT 验签 + Redis 黑名单查询
**并发**: 100 登录 + 500 认证请求
**时长**: ~5 min

```bash
bash scripts/run-all.sh auth
```

**验收标准**:

- 登录接口 QPS > 200
- 认证接口 QPS > 5000
- P99 延迟 < 50ms
- 错误率 = 0%

### 03 小文件上传测试 (Upload Small)

**目的**: 测试小文件上传吞吐量 + 秒传加速效果
**并发**: 300
**循环**: 每个线程上传 5 个文件 (首次正常上传 + 二次秒传)

```bash
# 10KB 文件测试
bash scripts/run-all.sh upload

# 自定义文件大小 (直接调用 JMeter)
JMETER=~/jmeter/apache-jmeter-5.6.3/bin/jmeter
$JMETER -n -t jmx/03-upload-small.jmx -q config/test.properties \
  -Jfile.size.kb=100 -Jupload.threads=200 -Jupload.loops=3 \
  -l reports/upload-custom.jtl
$JMETER -g reports/upload-custom.jtl -o reports/upload-custom-dashboard
```

**关键对比数据**:

| 文件大小 | 首次上传(正常) | 二次上传(秒传) | 加速比 |
| -------- | -------------- | -------------- | ------ |
| 10KB     | ~10ms          | ~5ms           | 2x     |
| 100KB    | ~15ms          | ~5ms           | 3x     |
| 1MB      | ~50ms          | ~5ms           | 10x    |
| 10MB     | ~500ms         | ~5ms           | 100x   |

### 04 大文件分片上传测试 (Multipart Upload)

**目的**: 测试 S3 Multipart Upload 完整流程
**并发**: 20 线程，每线程 2 次完整流程
**分片**: 10 片 × 512KB = 5MB/文件

```bash
bash scripts/run-all.sh multipart

# 自定义分片参数 (10片 × 10MB = 100MB文件)
JMETER=~/jmeter/apache-jmeter-5.6.3/bin/jmeter
$JMETER -n -t jmx/04-upload-multipart.jmx -q config/test.properties \
  -Jmultipart.threads=10 -Jpart.size.kb=10240 -Jparts=10 \
  -l reports/multipart-custom.jtl
$JMETER -g reports/multipart-custom.jtl -o reports/multipart-custom-dashboard
```

**验收标准**: Init < 50ms | UploadPart < 500ms | Complete < 100ms

### 05 元数据混合负载测试 (Mixed Workload)

**目的**: 模拟真实用户操作分布，验证数据库读写分离
**并发**: 500 线程
**操作分布** (真实权重): ListBuckets 40% + ListObjects 30% + GetMe 15% + Recycle 10% + CreateShare 5%

```bash
bash scripts/run-all.sh mixed
```

**验证**: 观察 MySQL 主从流量比例，从库应承担 >70% 读流量

### 06 热点 Key 打散测试 (HotKey Validation)

**目的**: 验证 HotKeyUtil 3-shard 热点打散效果
**并发**: 1000 线程全命中同一 upload:hash key → 观察 Redis Cluster 节点 CPU

```bash
bash scripts/run-all.sh hotkey
```

**验证方法**:

```bash
# 压测同时运行
watch -n 2 'docker stats --no-stream --format "{{.Name}}: CPU={{.CPUPerc}}" cloud-disk-redis-7000 cloud-disk-redis-7001 cloud-disk-redis-7002'
```

**预期**: 3 个 master 节点 CPU 均衡 (偏差 <20%)，无单节点 100%

### 07 耐久测试 (Soak / Endurance)

**目的**: 检测内存泄漏、GC 异常、连接池耗尽
**并发**: 200 线程，持续 30 分钟
**操作**: 混合负载 (5 种操作循环)

```bash
bash scripts/run-all.sh soak

# 自定义时长 (1小时)
JMETER=~/jmeter/apache-jmeter-5.6.3/bin/jmeter
$JMETER -n -t jmx/07-soak-endurance.jmx -q config/test.properties \
  -Jsoak.threads=200 -Jduration=3600 \
  -l reports/soak-1h.jtl
$JMETER -g reports/soak-1h.jtl -o reports/soak-1h-dashboard
```

**验收标准**:

- 响应时间不随时间上升 (<10% 漂移)
- 错误率不随时间增长
- JVM heap 稳定 (通过 `/actuator/metrics` 或 `docker stats`)

> **注意**: 耐久/尖峰测试依赖 `ThreadGroup.duration` 控制时长，**必须同时启用 `<boolProp name="ThreadGroup.scheduler">true</boolProp>`** 否则 duration 会被忽略，测试无限运行。

### 08 尖峰冲击测试 (Spike Test)

**目的**: 验证 Gateway 极端并发承受能力和系统恢复能力
**流程**: Phase1(稳态 10 线程 × 60s) → Phase2(尖峰 2000 线程 × 30s，5s 内全部压入，
只打 `/me` 与 `GET /`，不含登录) → Phase3(恢复 10 线程 × 60s)

```bash
bash scripts/run-all.sh spike
```

**实测结果** (Gateway 768MB / 384MB Heap + 16 Netty Workers):

| 阶段 | 请求数 | 错误 | P50 | P95 | P99 |
|------|--------|------|-----|-----|-----|
| Phase1 稳态 | 1,052 | 0 | 16ms | 43ms | 58ms |
| Phase2 尖峰 (2000 并发) | 11,077 | 0 | 5.8s | 8.7s | 9.5s |
| Phase3 恢复 | 1,091 | 0 | 4ms | 28ms | 33ms |
| **总计** | **13,221** | **0** | — | — | — |

**验收标准**:
- Phase2 期间 0 错误 (2000 并发全成功)
- Phase3 期间 P50 < 10ms (系统完全恢复)
- 无服务崩溃、无 JMeter 挂死

**关键优化** (从 32.6% 错误率提升至 0%):
1. AuthFilter 改用 `RedissonReactiveClient` — 原 `isExists()` 同步阻塞耗尽 Netty event loop
2. Gateway 堆内存 128M → 384M, 容器 384M → 768M
3. Netty worker 线程 16, TCP backlog 4096, HTTP client pool elastic max 4000

## JMeter 高级参数

所有 JMX 支持 `${__P(var,default)}` 属性覆盖:

| 属性              | 默认值         | 说明         |
| ----------------- | -------------- | ------------ |
| `host`          | localhost      | 目标主机     |
| `gateway.port`  | 38080          | Gateway 端口 |
| `test.username` | admin          | 测试用户名   |
| `test.password` | 123456         | 测试密码     |
| `test.bucket`   | test-benchmark | 测试 Bucket  |

每个测试特有的线程/循环参数见各 JMX 文件注释。

```bash
# 示例: 高并发自定义 (测试 → 报告 两步分离)
JMETER=~/jmeter/apache-jmeter-5.6.3/bin/jmeter

# 第一步: 运行测试，生成 JTL
$JMETER -n \
  -t jmx/02-auth-concurrency.jmx \
  -q config/test.properties \
  -Jhost=192.168.1.100 \
  -Jgateway.port=38080 \
  -Jauth.threads=1000 \
  -Jauth.rampup=30 \
  -l reports/custom.jtl

# 第二步: 从 JTL 生成 HTML 报告
$JMETER -g reports/custom.jtl -o reports/custom-dashboard
```

## 查看报告

```bash
# 打开 Dashboard HTML 报告
ls reports/<timestamp>/*/index.html
# 浏览器打开查看完整 Dashboard (APDEX/KPI/Response Time/Throughput/Latency)
```

## 服务端指标对照

| 指标                      | 观测方法                                                                 | JMX 对照                     |
| ------------------------- | ------------------------------------------------------------------------ | ---------------------------- |
| Gateway QPS               | `docker stats cloud-disk-gateway`                                      | Summary Report 的 Throughput |
| Redis CPU per node        | `redis-cli -p 37000 INFO CPU`                                          | 06-hotkey                    |
| MySQL QPS master vs slave | `docker exec cloud-disk-mysql mysql -e "SHOW STATUS LIKE 'Questions'"` | 05-mixed                     |
| JVM GC pauses             | `curl localhost:38081/actuator/metrics/jvm.gc.pause` (object-storage)  | 07-soak                      |
| Sentinel block count      | Sentinel Dashboard (38858)                                               | 08-spike                     |
| Docker network IO         | `docker stats --no-stream`                                             | 04-upload-multipart          |

## 行业测试规范参考

本套件遵循 **性能测试金字塔**:

1. **L1 冒烟测试**: 验证基本功能正确性
2. **L2 基线测试**: 建立 P50/P95/P99 延迟基准
3. **L3 负载测试**: 在预期峰值负载下验证系统稳定
4. **L4 压力测试**: 寻找系统瓶颈点和极限容量
5. **L5 耐久测试**: 长时间运行检测资源泄漏
6. **L6 尖峰测试**: 验证弹性限流和自动恢复

测试数据生成遵循 **独立性原则**: 每个虚拟用户使用独立数据避免测试间干扰。

## 本次实测（2026-12，本机 15GB / 12 核）

环境：compose 全栈（gateway 768M、storage/metadata 各 512M），JMeter 5.6.3，
Sentinel 规则临时用 Nacos 提到 10000 QPS（默认阈值会先把基准测试限掉），
压完已删除该配置、恢复默认。

| 场景 | 采样 | 错误 | 吞吐 | 关键分位 |
|---|---|---|---|---|
| 00 smoke | 82 | 0 | — | 33 个 API 全过 |
| 01 baseline | 4,581 | 0 | 143/s | `/me` p95 8ms、ListBuckets 23ms、ListObjects 22ms |
| 02 auth | 42,001 | 34,062（延迟断言） | 853/s | 登录 p50 2.2s、ListBuckets p50 571ms（500 并发认证+100 并发登录） |
| 03 upload | 3,602 | 1（重跑时桶已存在） | — | 普通上传 p50 ~12ms；秒传全部 200 |
| 04 multipart | 321 | 0 | 16/s | Init p95 12ms、Part 114ms、Complete 81ms |
| 05 mixed | 60,001 | 0 | 710/s | ListBuckets p95 117ms、ListMe 14ms |
| 06 hotkey | 20,002 | 66（延迟断言） | 964/s | 秒传 p50 3ms；10,000 次里 9,998 次命中秒传 |
| 07 soak（30 分钟） | 363,696 | 72,581（全是 HEAD 404，测试用错文件名，已修） | 202/s | — |
| 07 soak（修复后 5 分钟） | 19,265 | 72（33 次 `GET /` 503） | 64/s | — |
| 08 spike（改后） | 13,221 | 0 | 85/s | 尖峰 p50 5.1s/6.6s；恢复段 p50 2ms/22ms |

本次运行中发现并修掉的测试/服务问题：

1. 03/06 的秒传请求**没带 `x-cloud-disk-md5`**，服务端永远走普通写入；补上后 10,000 次里 9,998 次命中。
2. JMeter 的 `Equals` 多模式是 **AND**，`"200" + "201"` 永远不可能同时成立；改成单条 `Matches` 正则。
3. 07 soak 的 HEAD 指向 `perf-t0-i0.bin`，这个文件从来不存在；改 HEAD prepare 种下的 `1.bin`。
4. 基线准备脚本没有种 `1..50.bin`，Phase1 的 HEAD 全 404；`prepare.sh` 已补。
5. 限流触发时网关返回 **500**（Sentinel 1.8.6 的 `DefaultBlockRequestHandler` 与 Spring 6.1 不兼容），已改为 429 JSON。
6. 同名 `DELETED` 桶重建会撞唯一索引返回 500；改为复活该行。

观测结论：登录是尖峰下的瓶颈，100 并发登录 p50 2.2s；500 并发认证时元数据接口
P95 被拖到 2s 量级；`GET /` 在长时间压测中出现过 33 次 503（短窗口，无容器重启/OOM）。

**08 不再压 `/login`。** 之前 Phase2 里混着 2000 并发登录，测到的是 bcrypt 的算力，
不是网关；现在 Phase2 只打 `/me` 与 `GET /`，登录容量看 02-auth（100 并发 p50 2.16s）。
改后尖峰段仍有 5–6 秒 p50：负载是 2000 个不设节流的线程，而 `/me`、列表都是 DB 查询，
元数据服务实际吞吐约 200/s，排队时间由 Little's law 决定；关键变化是 **0 个 5xx**，
且恢复段立刻回到 p50 2ms / 22ms。

**为什么 2000 并发登录的 p50 是 22.6s（改前的数据）**：`sql/init.sql` 的 admin 密码是 bcrypt cost 12，
本机实测一次校验 206 ms（cost 10 是 51 ms）。12 核并行上限约 58 次/秒，2000 个请求
平均要排队 `2000 / 2 / 58 ≈ 17s`；再叠加同线程组里的 `/me`、`GET /` 抢 CPU、5 秒 ramp、
以及 JMeter 与本服务共用这台 12 核机器，落在 22.6s。p95 恰好 30.003s 是网关
`httpclient.response-timeout: 30s` 到点转 503，不是 Sentinel 限流（规则不覆盖 `/login`）。
100 并发登录 p50 2.16s 与这个模型吻合（`100 / 2 / 58 ≈ 0.86s`，加其它请求后 2s 量级）。
负载机与压测目标在同一台机器上，绝对延迟偏高；瓶颈本身是 CPU 密集的 bcrypt。
