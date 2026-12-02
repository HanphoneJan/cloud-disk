# 让机器客户端接入（S3 SigV4）

现状：网关只认 `Authorization: Bearer <JWT>`，数据面靠服务端向 MinIO 代签 URL，
所以 `aws-cli`、boto3、rclone 这类只签 SigV4 的客户端接不进来。这份文档是接入方案
与执行清单，按里程碑推进；每一格勾掉时，代码与本文档一起改。

## 结论先说

- **新增一条认证路径，不替换 JWT。** 浏览器仍然走 JWT + 服务端代签：前端不该持有
  AK/SK。机器客户端走 SigV4，两条路径长期并存。
- **入口仍是网关 38080，不另开 S3 专用端口。** S3 形状的路径被拆给两个后端
  （对象/分片 → `object-storage`，`GET /{bucket}?list-type=2` 与桶操作 →
  `object-metadata`），单开一个指向 storage 的端口会让 `aws s3 ls` 直接不可用。
- **验签落在两个服务里，既不放在网关，也不借 MinIO 的 Key。** 网关拆不出 S3 的
  规范请求；让 MinIO 直接对外会绕过 outbox 与索引，对象传得进去、列表里看不到。
- **授权必须先于签名。** 现在任何登录用户都能读写任何 Bucket，先补 owner 校验；
  否则换了签名方式，只是把「能进门」换了个门。

## 里程碑

### M0 测试脚手架

- [x] `scripts/s3/smoke.py`：boto3 走完建桶、上传、下载、HEAD、列对象、删除、分片
- [x] `scripts/s3/negative.py`：错 AK、错签名、越权、无认证
- [x] 起栈命令与 aws-cli 的两个坑写进 `scripts/s3/README.md`
- [x] 客户端环境：`uv venv` + `uv pip install boto3`（已验证可装）

### M1 对象级授权（前置）

- [x] `object-storage`：新增 `BucketOwnerFilter`（`OncePerRequestFilter`），
  路径首段即 Bucket 名，按 `X-User-Id` 校验 `bucket_info.owner_user_id`
- [x] 归属缓存 `bucket:owner:{bucket}`，TTL 5 分钟（比 `bucket:storage` 的 1 小时短，
  桶转移能及时生效）
- [x] `object-metadata`：`headBucket`、`deleteBucket`、`listObjectsV2`、
  `/admin/objects` 补同样的校验（`BucketOwnershipGuard`）
- [x] 内部调用（outbox 消费、定时任务）不经 HTTP，过滤器天然不覆盖；不要用
  「`X-User-Id` 为空」推断内部调用
- [x] 单测：`BucketOwnerFilterTest`（6 项）、`BucketControllerTest` 补越权与缺身份用例

### M2 AK/SK

- [x] `sql/init.sql` 新增 `access_key`（`user_id`、`access_key`、`secret_cipher`、
  `status`、`created_at`、`revoked_at`）
- [x] `object-metadata` 提供 `GET/POST/DELETE /api/access-keys`（JWT 保护，只能看自己的；
  secret 只在创建响应里出现一次）
- [x] SK 用 AES-GCM 加密存储，主密钥 `S3_KEY_ENCRYPTION_SECRET`（缺失即启动失败）；
  SK 不能 hash —— 验签要用原文算 HMAC
- [x] `object-storage` 只读该表（`StorageCredentialProvider`）
- 落地差异：AK → SK 的缓存没有放 Redis，而是放在 `SigV4AuthFilter` 的进程内
  `ConcurrentHashMap`（TTL 5 分钟）。理由是不必为每个 S3 请求打一次 Redis；
  代价与 Redis 方案相同：吊销后各实例最多沿用旧密钥 5 分钟。

### M3 SigV4 验签器

- [x] `common/.../sigv4/`：`SigV4Auth`、`SigV4CanonicalRequest`、`SigV4Verifier`
- [x] 两种入口：Authorization 头（`AWS4-HMAC-SHA256 Credential=…, SignedHeaders=…, Signature=…`）
  与 presign query（`X-Amz-Algorithm…`）
- [x] 细节：S3 的 URI 规范化**不做**二次编码；query 按 key 排序；header 名小写、值 trim；
  payload hash 取 `x-amz-content-sha256`（presign 默认 `UNSIGNED-PAYLOAD`）；
  `x-amz-date` 与本地时钟差 > 15 分钟回 `RequestTimeTooSkewed`；service 必须是 `s3`，
  region 接受任意值
- [x] 初版不重算 body 哈希（省掉一遍大文件 CPU），「接受客户端声明的 payload hash」写进
  《已知边界》
- [x] 单测用向量对拍：同一组请求先用 botocore 的 `S3SigV4Auth` 签出，再钉进 Java 测试
  （`SigV4VerifierTest`，9 项）。比手抄官方向量更容易复核，也避免了自签自验。

### M4 接入

- [x] `AuthFilter`：`Authorization` 以 `AWS4-HMAC-SHA256 ` 开头，或 query 里
  `X-Amz-Algorithm=AWS4-HMAC-SHA256` 时跳过 JWT，其余不变。
  刻意不认「只有 `X-Amz-Signature`」的请求 —— 那应当走 JWT 分支吃 401，
  不能凭一个参数就跳过鉴权。
- [x] 网关 `default-filters: PreserveHostHeader`（SigV4 签的是 Host，改了就验不过）
- [x] `common` 的 `SigV4AuthFilter` 由两个服务自动注册（两者都扫 `com.clouddisk.common`），
  验签成功用 `UserIdRequestWrapper` 覆盖 `X-User-Id`
- [x] Sentinel 不需要改：SigV4 流量走同一批 route id

### M5 响应语义与兼容性

| 操作 | 现在 | 机器客户端要的 |
|---|---|---|
| PutObject | 201 + JSON 体 | 200 + `ETag` 头 |
| DeleteObject | 200 + JSON | 204，无体 |
| GetObject | 302 跳 MinIO | SigV4 请求直出字节（SDK 会把 Bearer 带去 MinIO） |
| CopyObject | 认 `x-copy-source` | 认 `x-amz-copy-source`，回 `CopyObjectResult` XML |
| ListObjectsV2 | 前 1000 条，无分页 | `IsTruncated` / `NextContinuationToken` / `CommonPrefixes` |
| 错误响应 | JSON `Result` | `<Error><Code>…</Code></Error>` |
| CreateMultipartUpload | JSON | `<InitiateMultipartUploadResult>` XML |
| ListBuckets | owner 过滤的 JSON | `<ListAllMyBucketsResult>` XML |

- [x] 只在 SigV4 请求上切语义（`S3RequestMarker` 标记来源），JWT 路径的 JSON 契约不动
- [x] 修 `prefix` 前导斜杠：查询时补 `/`、输出时去掉；`continuation-token` 也接上了
  （之前这个参数被忽略，超过 1000 个对象会翻不了页）
- `ListParts` 也改成 `ListPartsResult` XML（`aws s3 cp` 断点续传与 boto3 `list_parts` 会用到）。
  仍未改的是 `POST ?presigned-url`：它是管理台接口，S3 客户端不调它。

## 升级已有环境

`access_key` 表在 `sql/init.sql` 里，但初始化脚本只在 **数据卷为空** 时执行。
已经有数据的库需要手工补一次：

```sql
CREATE TABLE IF NOT EXISTS access_key (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    access_key VARCHAR(64) NOT NULL UNIQUE,
    secret_cipher VARCHAR(512) NOT NULL,
    status ENUM('ACTIVE','REVOKED') NOT NULL DEFAULT 'ACTIVE',
    description VARCHAR(128),
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revoked_at DATETIME NULL,
    INDEX idx_access_key_user (user_id)
) ENGINE=InnoDB;
```

两个业务服务都要有 `S3_KEY_ENCRYPTION_SECRET`，值必须一致；缺了服务起不来（故意的）。

## 验收

`aws-cli s3 cp/ls/rm` 与 boto3 以 `--endpoint-url http://localhost:38080` 全部通过；
错签名/过期/越权三个负例被拒且错误码正确；JWT 老路径与离线包行为不变。

### 实测记录（2026-12，compose 全栈 + 网关 38080）

- boto3（`scripts/s3/smoke.py`）：建桶 / HEAD 桶 / 上传 / HEAD 对象 / 下载 / 列对象 /
  复制 / 分片上传（10 MiB，两段）/ 删除，9 项全过。
- aws-cli 1.46.3：`s3 cp`（含 `dir/` 嵌套 key）、`s3 ls`（含 `PRE dir2/`）、
  `s3 ls --recursive`、`s3 cp` 下载、`s3 rm`、`s3 mb` / `s3 rb` / `s3api head-bucket`
  全部通过。
- 负例（`scripts/s3/negative.py`）：错误密钥 403 `SignatureDoesNotMatch`、
  越权 Bucket 403 `AccessDenied`、无认证 401（网关 JWT）。
- 新增单测覆盖：网关分流（8，含「只带 X-Amz-Signature 不能绕过 JWT」）、
  AK 签发接口（4，secret 不外泄）、归属缓存（4）、AK→SK 解密（2）、
  XML 请求体解析（4）、S3 错误与复制 XML（2）、分片 Init/Complete XML（2）。
- 单测：`mvn -o test` 118 项全绿（common 16 / gateway 8 / storage 50 / metadata 44）。

### 实测中修掉的四处

1. **CompleteMultipartUpload 415**：boto3 给这个接口发的 Content-Type 是
   `application/octet-stream`，Spring 选不到 XML 转换器。改成按 body 形状解析
   （`S3Xml`），不再依赖 Content-Type。
2. **`aws s3 ls` 报 `list index out of range`**：库里 key 带前导斜杠，delimiter
   在首位切出空前缀 `<Prefix></Prefix>`。改成按「去掉前导斜杠的 key」计算公共前缀，
   并把目录项从 `Contents` 里剔除。
3. **新桶的第一次分片上传报 `NoSuchBucket`**：`CreateBucket` 只写 MySQL，MinIO 的桶要等第一次写入才建，而 `createMultipartUpload` 没补这一步。已挪成 `StorageBackendFactory.ensureBucketExists`，单段与分片共用。
4. **`s3 rb --force` 立刻 `BucketNotEmpty`**：对象索引是 outbox 异步补的，
   删完对象马上删桶会赶上索引还没翻转。稍等重试即可（S3 是强一致的，这里是
   架构上的最终一致，不是 bug）。

## 风险

- **302 与 SDK**：boto3 会跟 302，并把 `Authorization` 带到 MinIO，被 MinIO 拒。
  M5 之前 `get_object` 失败不说明签名写错了。
- **aws-cli v2 默认流式校验**：不关 trailer 时会发 `STREAMING-UNSIGNED-PAYLOAD-TRAILER`，
  初版不支持分块签名，用环境变量规避并写进文档。
- **密钥缓存一致性**：吊销后最多 5 分钟旧 AK 仍可用；要么接受，要么加失效广播。
- **自研验签的正确性**：靠官方向量 + 两种客户端交叉验证，不靠肉眼看签名。

## 不做

virtual-hosted style 域名、ACL / Bucket Policy、Object Lock、版本控制、
`aws-chunked` 流式签名、用 SigV4 替换 JWT。
