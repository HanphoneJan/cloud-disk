# S3 兼容测试脚本

机器客户端（boto3 / aws-cli）对 cloud-disk 的验收脚本。方案与里程碑见
`docs/s3-sigv4.md`。

## 准备

```bash
uv venv .venv-s3
uv pip install --python .venv-s3/bin/python boto3
```

起最小联调集（不要一次 `docker compose up`，内存不够）：

```bash
docker compose up -d \
  mysql mysql-slave mysql-replication-init \
  redis-7000 redis-7001 redis-7002 redis-7003 redis-7004 redis-7005 redis-cluster-init \
  rabbitmq minio nacos gateway object-storage object-metadata
```

## 跑

```bash
S3_ENDPOINT=http://localhost:38080 \
S3_ACCESS_KEY=<AK> S3_SECRET_KEY=<SK> \
.venv-s3/bin/python scripts/s3/smoke.py

# 负例还要第二个用户的密钥
S3_OTHER_ACCESS_KEY=<AK2> S3_OTHER_SECRET_KEY=<SK2> \
.venv-s3/bin/python scripts/s3/negative.py
```

## aws-cli 的两个坑

- aws-cli v2 默认发 `STREAMING-UNSIGNED-PAYLOAD-TRAILER`，服务端初版不支持分块签名，
  先 `export AWS_REQUEST_CHECKSUM_CALCULATION=when_required`。
- 必须带 `--endpoint-url http://localhost:38080`，并用 path-style
  （`aws configure set default.s3.addressing_style path`）。
