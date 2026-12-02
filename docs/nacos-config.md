# Nacos 动态配置初始化

## 1. Sentinel 网关流控规则

在 Nacos 控制台 (http://localhost:38848/nacos) 中创建以下配置：

- **Data ID:** `sentinel-rules.json`
- **Group:** `DEFAULT_GROUP`
- **命名空间:** `public`
- **配置格式:** JSON
- **配置内容:**

```json
[
  {
    "resource": "object-storage-write",
    "count": 200.0,
    "intervalSec": 1,
    "controlBehavior": 0,
    "maxQueueingTimeoutMs": 500
  },
  {
    "resource": "multipart-uploads",
    "count": 200.0,
    "intervalSec": 1,
    "controlBehavior": 0,
    "maxQueueingTimeoutMs": 500
  },
  {
    "resource": "object-storage-get",
    "count": 100.0,
    "intervalSec": 1,
    "controlBehavior": 0,
    "maxQueueingTimeoutMs": 500
  },
  {
    "resource": "list-objects",
    "count": 50.0,
    "intervalSec": 1,
    "controlBehavior": 0,
    "maxQueueingTimeoutMs": 500
  }
]
```

> `resource` 必须是 `gateway/src/main/resources/application.yml` 里的 **route id**，不是 URL 路径，也不是后端地址。网关适配器按 route id 找规则，名字对不上不会报错，只是不生效 —— gateway 启动后会把对不上的规则打成 warn 日志（`matches no route id`）。
>
> Nacos 上的规则按资源名覆盖默认规则里的同名项，没提到的资源继续用默认值。所以一份过期的配置（比如还写着改名前的 id）最多只影响自己声明的那几条，不会把整套默认保护一起冲掉。

> 限流触发时的响应不在这份配置里：网关用 `spring.cloud.sentinel.scg.fallback`
> 返回 429 JSON。Sentinel 1.8.6 自带的 `DefaultBlockRequestHandler` 在 Spring 6.1 下
> 会 `NoSuchMethodError`，把被限流的请求变成 500，所以必须保留这段 fallback。

## 2. 使用方法

1. 启动所有服务后，访问 Nacos 控制台: http://localhost:38848/nacos
2. 默认用户名/密码: `nacos` / `nacos`
3. 在"配置管理" → "配置列表"中，点击 "+" 新建配置
4. 填入上述 Data ID、Group 和配置内容
5. 发布后，gateway 服务会自动热加载新规则（通过 Sentinel NacosDataSource 监听机制）

## 3. 动态调整限流阈值

- 在 Nacos 控制台中修改 `sentinel-rules.json` 配置
- 发布后 gateway 自动感知变更并更新 Sentinel 规则
- 无需重启任何服务

## 4. 回退机制

如果 Nacos 不可用或 `sentinel-rules.json` 配置不存在，gateway 会使用硬编码的默认规则：
- `object-storage-write`: 200 QPS
- `multipart-uploads`: 200 QPS
- `object-storage-get`: 100 QPS
- `list-objects`: 50 QPS

每个 route id 单独计数，所以写入方向实际是 400 QPS（普通写 200 + 分片 200）；要卡总写入量得用 Sentinel 的自定义 API 分组把几条路由并到一个资源名下。
