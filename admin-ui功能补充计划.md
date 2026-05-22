# Admin-UI 功能补充实现计划

## 背景

后台已实现 6 项功能，但 admin-ui 前端未覆盖：Pre-signed URL、秒传（MD5）、CopyObject、分页、批量操作、存储后端展示。需在 admin-ui 中补齐这些功能的 UI 和 API 调用。

## 技术栈与模式

| 层面 | 技术 | 模式 |
|------|------|------|
| 路由 | TanStack Router | `beforeLoad` auth guard |
| 服务端状态 | TanStack Query | `useQuery` 查询, `useMutation` 变更 |
| 客户端状态 | useState | 表单、UI 开关 |
| HTTP | Axios (apiClient) + XHR (上传进度) | 拦截器注入 Bearer token, 401 跳转 |
| UI | shadcn/ui | Dialog, Button, Input, DropdownMenu, Checkbox |
| i18n | react-i18next | `t('common.xxx')` / `t('pages:xxx')` |

---

## 功能 1: Pre-signed URL（预签名链接）

### 目标
右键菜单增加"生成预签名链接"，弹出对话框展示 URL、过期时间、复制按钮。

### 后端 API
```
POST /{bucket}/{*objectKey}?presigned-url
Query: method=GET (默认) | PUT, expiry=3600 (默认, 1-604800)
Response: { url, method, expiresIn, bucket, objectKey }
```

### 修改清单

**1.1 types/api.ts** — 新增类型
```ts
interface PresignedUrlRequest {
  bucket: string
  objectKey: string
  method?: 'GET' | 'PUT'
  expiry?: number
}

interface PresignedUrlResponse {
  url: string
  method: string
  expiresIn: number
  bucket: string
  objectKey: string
}
```

**1.2 api/objects.ts** — 新增 API 函数
```ts
export async function generatePresignedUrl(
  bucket: string, objectKey: string, method: 'GET' | 'PUT' = 'GET', expiry: number = 3600
): Promise<PresignedUrlResponse> {
  const res = await apiClient.post<ApiResponse<PresignedUrlResponse>>(
    `/${encodePath(bucket)}/${encodePath(objectKey)}`,
    null,
    { params: { 'presigned-url': '', method, expiry } }
  )
  return res.data.data!
}
```

**1.3 components/PresignedUrlDialog.tsx**（新建）
- Props: `{ bucketName, objectKey, open, onClose }`
- 调用 `generatePresignedUrl(bucketName, objectKey)` 获取 URL
- 展示：URL（可选中文本）、过期时间、HTTP 方法
- "复制链接" 按钮 → `navigator.clipboard.writeText(url)`
- 参考 `CreateShareDialog` 的 dialog 模式

**1.4 pages/FileBrowserPage.tsx**
- 新增状态 `presignTarget: string | null`
- `FileContextMenu` 新增菜单项"生成预签名链接" → 设置 presignTarget
- 渲染 `<PresignedUrlDialog bucketName={bucket} objectKey={presignTarget} open={!!presignTarget} onClose={() => setPresignTarget(null)} />`

**1.5 i18n 新增 keys（zh-CN）**
```json
// common.json
"contextMenu": { "presign": "生成预签名链接" }

// pages.json  
"presignedUrl": {
  "title": "预签名链接",
  "desc": "此链接可直接访问 MinIO，无需认证，有时效性",
  "method": "方法",
  "expiresIn": "有效期",
  "seconds": "秒",
  "copySuccess": "已复制到剪贴板",
  "copyFailed": "复制失败"
}
```

---

## 功能 2: 秒传（Instant Upload / MD5）

### 目标
上传文件前用 spark-md5 计算 MD5，通过 `x-cloud-disk-md5` 请求头发送。后端若秒传命中，跳过实际上传。

### 后端 API
```
PUT /{bucket}/{*objectKey}
Header: x-cloud-disk-md5: <md5-hex>
Response: { instant: boolean, objectKey, etag }
```

### 修改清单

**2.1 安装依赖**
```bash
cd admin-ui && pnpm add spark-md5
```

**2.2 types/api.ts**
```ts
// UploadInitResponse 已存在但可能缺少 instant 字段，补充：
interface UploadInitResponse {
  objectKey: string
  etag: string
  instant: boolean
}
```

**2.3 api/objects.ts**
- `uploadFile()` 的返回值改为 `Promise<UploadInitResponse>`（原来是 `Promise<void>`）
- 新增 `md5Hash?: string` 参数
- 在 PUT 请求中增加 `x-cloud-disk-md5` 请求头

**2.4 pages/FileBrowserPage.tsx**
- `uploadSingleFile()` 修改：
  1. 上传前：用 `FileReader` + `SparkMD5` 计算文件 MD5（对大文件用增量计算）
  2. 调用 `uploadFile(bucket, key, body, contentType, md5Hash)` 时传入 MD5
  3. 检查响应 `instant`：若为 true，跳过实际上传，显示"秒传成功"
  4. 若 instant=false，继续正常上传流程

**2.5 i18n 新增 keys**
```json
// pages.json
"fileBrowser": {
  "instantUpload": "秒传命中，跳过上传",
  "computingHash": "正在计算文件指纹..."
}
```

---

## 功能 3: CopyObject（复制对象）

### 目标
右键菜单增加"复制到..."，弹出对话框让用户输入目标路径，在当前 Bucket 内复制文件。

### 后端 API
```
PUT /{bucket}/{destKey}
Header: x-copy-source: /{srcBucket}/{srcKey}
```

### 修改清单

**3.1 api/objects.ts** — 新增函数
```ts
export async function copyObject(srcBucket: string, srcKey: string, destBucket: string, destKey: string): Promise<void> {
  await apiClient.put(
    `/${encodePath(destBucket)}/${encodePath(destKey)}`,
    null,
    { headers: { 'x-copy-source': `/${srcBucket}/${srcKey}` } }
  )
}
```

**3.2 components/CopyObjectDialog.tsx**（新建）
- Props: `{ bucketName, objectKey, open, onClose }`
- 输入：目标路径（默认同目录，文件名加 `-copy` 后缀）
- 调用 `copyObject(bucketName, objectKey, bucketName, destKey)` → 成功后关闭并刷新文件列表

**3.3 pages/FileBrowserPage.tsx**
- 新增状态 `copyTarget: string | null`
- `FileContextMenu` 新增"复制到..." → 设置 copyTarget
- 渲染 `<CopyObjectDialog />`

**3.4 i18n 新增 keys**
```json
// common.json
"contextMenu": { "copyTo": "复制到..." }

// pages.json
"copyObject": {
  "title": "复制对象",
  "desc": "将文件复制到当前 Bucket 的其他位置",
  "destPlaceholder": "目标路径，如 folder/copy.txt",
  "copySuccess": "复制成功",
  "copyFailed": "复制失败"
}
```

---

## 功能 4: 分页（Pagination）

### 目标
文件列表底部加"加载更多"按钮，点击后用 `continuationToken` 追加获取下一页。

### 修改清单

**4.1 pages/FileBrowserPage.tsx**
- 新增状态：
  - `allFiles: ObjectFile[]` — 累积所有分页数据
  - `allFolders: string[]` — 累积所有分页数据
  - `continuationToken: string | null` — 分页 token
  - `hasMore: boolean` — 是否还有更多
  - `loadingMore: boolean`
- `useQuery` 改为手动模式，或保留原查询作为首页加载，新增 `fetchNextPage` 函数
- 用户点击"加载更多"→ 调用 `listObjects({ bucketName, prefix, delimiter: '/', maxKeys: 1000, continuationToken })` → 将返回的 files/folders 追加到 allFiles/allFolders
- 当 `prefix` 或 `bucket` 变化时，重置累积数据
- 列表底部渲染：`{hasMore && <Button onClick={loadMore}>加载更多</Button>}`

**4.2 i18n 新增 keys**
```json
// common.json
"button": { "loadMore": "加载更多" },
"status": { "loadingMore": "加载中..." }
```

---

## 功能 5: 批量操作

### 目标
文件行前增加 checkbox，表头增加"全选"checkbox，选择后显示批量删除按钮。

### 修改清单

**5.1 pages/FileBrowserPage.tsx**
- 新增状态：
  - `selectedKeys: Set<string>` — 选中的文件/文件夹 key
  - `isAllSelected: boolean` — 是否全选
- 表头增加 checkbox："全选/取消全选"
- 每行增加 checkbox（仅文件行，文件夹可选）
- 选中项 > 0 时：显示浮动批量操作栏或表头区域显示"已选 N 项 [批量删除]"
- `handleBatchDelete()`：逐个调用 `deleteObject`，完成后清空选择、刷新列表
- 加确认对话框

**5.2 api/objects.ts**（已有 `deleteObject`，无需新增，但可加批量删除优化）
```ts
// 可选优化：后端 POST /{bucket}?delete 已支持批量删除
export async function deleteObjects(bucket: string, keys: string[]): Promise<string[]> {
  const res = await apiClient.post<ApiResponse<{ Deleted: string[] }>>(
    `/${encodePath(bucket)}`,
    { objects: keys.map(k => ({ key: k })) },
    { params: { delete: '' } }
  )
  return res.data.data!.Deleted
}
```

**5.3 i18n 新增 keys**
```json
// common.json
"button": { "batchDelete": "批量删除", "selectAll": "全选", "deselectAll": "取消全选" },
"confirm": { "batchDeleteWarning": "确定要删除选中的 {count} 个文件吗？" }
```

---

## 功能 6: 存储后端展示

### 目标
BucketCard 上显示存储类型徽标（MINIO / LOCAL / OSS）。

### 前提
后端 `GET /` (listBuckets) 当前**不返回** `storageType` 字段。需要先在 object-metadata 后端补充该字段。

### 修改清单

**6.1 后端 object-metadata BucketController.listBuckets()**
- 在返回的 Map 中增加 `"StorageType": b.getStorageType()`
- `BucketInfo` 实体已有 `storageType` 字段（ENUM: MINIO/LOCAL/OSS），只需在响应中透出

**6.2 admin-ui types/api.ts**
```ts
interface Bucket {
  Name: string
  CreationDate: string
  ObjectCount: string
  TotalSize: string
  StorageType?: 'MINIO' | 'LOCAL' | 'OSS'  // 新增
}
```

**6.3 components/BucketCard.tsx**
- 在 Bucket 名称或底部显示存储类型 Badge
- MINIO → 蓝色, LOCAL → 绿色, OSS → 橙色
```tsx
{storageType && <Badge variant="outline">{storageType}</Badge>}
```

**6.4 i18n 新增 keys**
```json
// pages.json buckets 节点
"storageType": "存储类型"
```

---

## 实现顺序与依赖

```
第1轮（无依赖，可并行）:
  F1: Pre-signed URL UI      (前端独立)
  F2: 秒传 MD5               (前端 + spark-md5)
  F6: 存储后端展示            (需后端改1行 + 前端)

第2轮（依赖少）:
  F3: CopyObject             (前端独立)
  F4: 分页                   (前端独立，修改 FileBrowserPage)

第3轮（依赖 F4 分页基础）:
  F5: 批量操作               (与分页共享 selectedKeys 逻辑)
```

## 涉及文件汇总

| 操作 | 文件 | 关联功能 |
|------|------|---------|
| 修改 | `types/api.ts` | F1 F2 F6 |
| 修改 | `api/objects.ts` | F1 F2 F3 F5 |
| 修改 | `pages/FileBrowserPage.tsx` | F1 F2 F3 F4 F5 |
| 新建 | `components/PresignedUrlDialog.tsx` | F1 |
| 新建 | `components/CopyObjectDialog.tsx` | F3 |
| 修改 | `components/BucketCard.tsx` | F6 |
| 修改 | `i18n/locales/zh-CN/common.json` | F1 F3 F4 F5 |
| 修改 | `i18n/locales/zh-CN/pages.json` | F1 F2 F3 |
| 修改 | `i18n/locales/en/common.json` | F1 F3 F4 F5 |
| 修改 | `i18n/locales/en/pages.json` | F1 F2 F3 |
| 修改 | `object-metadata/.../BucketController.java` | F6 |
| 安装 | `admin-ui/` `pnpm add spark-md5` | F2 |

## 验证步骤

1. `cd admin-ui && pnpm build` — 确保编译通过
2. 逐个功能手动验证：
   - F1: 右键文件 → 生成预签名链接 → 复制 URL → 浏览器打开 → 下载成功
   - F2: 上传 >5MB 文件 → 再上传相同文件 → 秒传命中，瞬间完成
   - F3: 右键文件 → 复制到 → 输入新路径 → 刷新列表看到副本
   - F4: 文件夹有 >1000 个文件 → 底部出现"加载更多" → 点击追加
   - F5: 勾选多个文件 → 批量删除 → 确认 → 文件消失
   - F6: 首页看到每个 Bucket 卡片上的存储类型标签
