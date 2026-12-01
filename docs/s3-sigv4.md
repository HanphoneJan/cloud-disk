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

- [ ] `sql/init.sql` 新增 `access_key`（`user_id`、`access_key`、`secret_cipher`、
  `status`、`created_at`）
- [ ] `object-metadata` 提供 `GET/POST/DELETE /api/access-keys`（JWT 保护，只能看自己的）
- [ ] SK 用 AES-GCM 加密存储，主密钥 `S3_KEY_ENCRYPTION_SECRET`（32 字节，缺失即启动失败）；
  SK 不能 hash —— 验签要用原文算 HMAC
- [ ] `object-storage` 只读该表，结果缓存 `s3:ak:{accessKey}` 5 分钟；吊销时主动删缓存

### M3 SigV4 验签器

- [ ] `common/.../sigv4/`：`SigV4Request`、`CanonicalRequest`、`SigV4Verifier`
- [ ] 两种入口：Authorization 头（`AWS4-HMAC-SHA256 Credential=…, SignedHeaders=…, Signature=…`）
  与 presign query（`X-Amz-Algorithm…`）
- [ ] 细节：S3 的 URI 规范化**不做**二次编码；query 按 key 排序；header 名小写、值 trim；
  payload hash 取 `x-amz-content-sha256`（presign 默认 `UNSIGNED-PAYLOAD`）；
  `x-amz-date` 与本地时钟差 > 15 分钟回 `RequestTimeTooSkewed`；service 必须是 `s3`，
  region 接受任意值
- [ ] 初版不重算 body 哈希（省掉一遍大文件 CPU），「接受客户端声明的 payload hash」写进
  《已知边界》
- [ ] 单测用 AWS 官方 `aws-sig-v4-test-suite` 向量，不自造用例

### M4 接入

- [ ] `AuthFilter`：`Authorization` 以 `AWS4-HMAC-SHA256 ` 开头，或 query 带
  `X-Amz-Signature` 时跳过 JWT，其余不变
- [ ] 网关路由加 `preserveHostHeader`（SigV4 签的是 Host，改了就验不过）
- [ ] 两个服务各注册一个过滤器包装 `common` 的验签器，成功后用
  `HttpServletRequestWrapper` 覆盖 `X-User-Id`
- [ ] Sentinel 不需要改：SigV4 流量走同一批 route id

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

- [ ] 只在 SigV4 请求上切语义（request attribute 标记来源），JWT 路径的 JSON 契约不动
- [ ] 修 `prefix` 前导斜杠：`prefix=dir/` 匹配不到 `/dir/a.txt`（《已知边界》§4）

## 验收

`aws-cli s3 cp/ls/rm` 与 boto3 以 `--endpoint-url http://localhost:38080` 全部通过；
错签名/过期/越权三个负例被拒且错误码正确；JWT 老路径与离线包行为不变。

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
