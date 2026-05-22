# Admin UI

cloud-disk 管理后台前端，基于 React 19 + Vite + shadcn/ui 构建。

## 技术栈

| 类别         | 技术                               |
| ------------ | ---------------------------------- |
| 框架         | React 19 + TypeScript              |
| 构建工具     | Vite 8                             |
| 路由         | @tanstack/react-router (代码式路由) |
| 状态管理     | zustand                            |
| 服务端状态   | @tanstack/react-query              |
| HTTP 客户端  | axios                              |
| UI 组件      | shadcn/ui (Radix UI + Tailwind CSS) |
| 国际化       | i18next + react-i18next            |

## 项目结构

```
src/
├── api/
│   ├── client.ts       # axios 实例、baseURL、JWT 拦截器、401 处理
│   ├── base-url.ts     # API base URL（环境变量 VITE_API_BASE_URL）
│   ├── auth.ts         # 登录/登出/获取用户信息
│   ├── buckets.ts      # Bucket CRUD
│   ├── objects.ts      # 对象上传/下载/删除、分片上传
│   ├── shares.ts       # 分享链接 CRUD
│   └── recycle.ts      # 回收站操作
├── components/
│   ├── ui/             # shadcn/ui 基础组件
│   ├── AppLayout.tsx   # 侧边栏 + 主内容区布局
│   └── CreateShareDialog.tsx
├── pages/
│   ├── LoginPage.tsx       # 登录页
│   ├── FileBrowserPage.tsx # 文件浏览 + 上传/下载 + 分片上传
│   ├── BucketListPage.tsx  # Bucket 管理
│   ├── ShareListPage.tsx   # 分享链接管理
│   ├── ShareAccessPage.tsx # 公开分享访问页
│   ├── RecycleBinPage.tsx  # 回收站
│   └── NotFoundPage.tsx    # 404 页面
├── stores/
│   ├── auth.ts    # 认证状态（token、用户信息、同步初始化）
│   └── locale.ts  # 国际化状态（zh-CN / en）
├── i18n/
│   ├── index.ts           # i18next 初始化
│   └── locales/{zh-CN,en}/ # 语言资源
├── lib/
│   └── utils.ts   # 工具函数（formatBytes、cn 等）
└── types/
    └── api.ts     # API 类型定义
```

## 路由设计

```
rootRoute
  ├── /login           → LoginPage (无需登录)
  ├── app (AppLayout)  → beforeLoad: 鉴权守卫，未登录重定向 /login
  │   ├── /                → FileBrowserPage (Bucket 选择)
  │   ├── /browse/$bucket  → FileBrowserPage (浏览文件)
  │   ├── /buckets         → BucketListPage
  │   ├── /shares          → ShareListPage
  │   ├── /recycle         → RecycleBinPage
  ├── /s/$token        → ShareAccessPage (公开分享，无需登录)
  └── *                → NotFoundPage (404)
```

## 环境配置

| 文件 | 用途 |
| ---- | ---- |
| `.env.development` | 开发环境：`VITE_API_BASE_URL=http://localhost:38080` |
| `.env.production`  | 生产环境：`VITE_API_BASE_URL=`（空 = 同源相对路径） |

开发模式下前端直接跨域请求 Gateway (38080)，Gateway 已配置 CORS 放行所有来源。

## 开发

```bash
# 安装依赖
pnpm install

# 启动开发服务器 (http://localhost:5173)
pnpm dev

# 生产构建
pnpm build

# 预览生产构建
pnpm preview
```

## API 请求流程

```
Browser (localhost:5173)
  │  axios / XHR 请求
  │  baseURL = http://localhost:38080 (dev)
  │  或 baseURL = "" (prod, 同源)
  ▼
Spring Cloud Gateway (localhost:38080)
  │  CorsConfig → AuthFilter (JWT 校验) → 路由匹配
  ▼
object-metadata / object-storage
```

- 上传进度通过 XHR `upload.onprogress` 实现（axios 不支持上传进度回调）
- 401 响应触发 Auth Store 清除 token，并通过 router 导航到 `/login`
- 认证状态在 Zustand create 时同步从 localStorage 初始化，无竞态条件
