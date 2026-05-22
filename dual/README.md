# 双机部署方案

在单机 `docker-compose.yml` 的基础上，将业务服务（object-storage、object-metadata）拆分到第二台机器运行。

## 架构

```
Machine A                         Machine B
├── MySQL 主 + 从                  ├── object-storage  (host 网络, :38081)
├── Redis Cluster (6节点)          └── object-metadata (host 网络, :38082)
├── RabbitMQ
├── MinIO
├── Nacos
├── Sentinel Dashboard
├── XXL-Job Admin
└── Gateway (:38080)
```

Machine B 业务服务通过 Nacos 服务发现注册自身 IP，Gateway 通过 `lb://` 自动路由。

## 前置条件

- [ ] 两台机器在同一局域网，能互相 ping 通
- [ ] 两台机器都安装了 Docker
- [ ] Machine B 上已 clone 本项目（或同步了代码）
- [ ] Machine B 上 Java 21 + Maven 可用（用于编译，或从 Machine A 传 JAR）
- [ ] Machine A 的防火墙允许以下端口的入站连接：

| 端口 | 服务 |
|------|------|
| 38848, 39848 | Nacos |
| 33306, 33307 | MySQL |
| 37000-37005 | Redis Cluster |
| 35672 | RabbitMQ |
| 39000 | MinIO |

## 快速开始

### 1. 配置 Machine A 的 IP

编辑 `dual/.env.dual`，将 `MACHINE_A_IP` 改为 Machine A 的实际局域网 IP：

```bash
# 在 Machine A 上查看 IP
ip addr show | grep "inet " | grep -v 127.0.0.1
```

### 2. Machine A: 启动基础设施

```bash
cd cloud-disk
docker compose -f dual/docker-compose.a.yml up -d

# 等待全部 healthy（2-3 分钟）
docker compose -f dual/docker-compose.a.yml ps
```

### 3. Machine B: 编译并启动业务服务

**方式一：正常编译（推荐）**
```bash
cd cloud-disk

# 编译（跳过测试加快速度）
make package-fast
# 或: mvn package -pl common,object-storage,object-metadata -DskipTests

# 启动
docker compose -f dual/docker-compose.b.yml --env-file dual/.env.dual up -d
```

**方式二：从 Machine A 传 JAR（Machine B 无 JDK 时）**
```bash
# 在 Machine A 上编译
make package-fast

# 传到 Machine B
scp object-storage/target/object-storage-1.0.0-SNAPSHOT.jar user@machine-b:~/cloud-disk/object-storage/target/
scp object-metadata/target/object-metadata-1.0.0-SNAPSHOT.jar user@machine-b:~/cloud-disk/object-metadata/target/

# 在 Machine B 上用 docker cp 方式部署（见 CLAUDE.md 场景一 2b）
```

### 4. 验证

```bash
# 在任意机器上测试
curl -s -w "\nHTTP:%{http_code}" -X POST http://<machine-a-ip>:38080/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"123456"}'

# 检查 Nacos — Machine B 的服务应该在线
# 浏览器打开: http://<machine-a-ip>:38848/nacos
# 服务列表应显示: gateway, object-storage, object-metadata 全部 UP
```

## 回退到单机模式

```bash
# Machine B: 停掉业务服务
docker compose -f dual/docker-compose.b.yml down

# Machine A: 回到项目根目录，用原始 docker-compose.yml 启动
docker compose -f dual/docker-compose.a.yml down
cd ..
docker compose up -d
```

## 故障排查

| 现象 | 原因 | 解决 |
|------|------|------|
| Machine B 服务启动后立刻退出 | 连不上 Nacos | 检查 `MACHINE_A_IP` 是否正确，防火墙是否放行 38848 |
| Gateway 路由返回 503 | Nacos 中无可用实例 | 检查 Nacos 控制台中 object-storage/metadata 是否在线 |
| Redis 连接失败 | 防火墙未放行 37000-37005 | Machine A: `sudo ufw allow 37000:37005/tcp` |
| 秒传 / 分片上传失败 | 业务服务 IP 无法被 Gateway 回连 | 检查两台机器是否能互相 ping 通 |
| Gateway 通过 Nacos 拿到的是 Docker 内部 IP | Machine B 没用 host 网络 | 确认 `docker-compose.b.yml` 中服务有 `network_mode: host` |
