SHELL := /bin/bash
.PHONY: package test clean install deploy config

# 默认目标
all: package

# 自动检测本机 IP 并写入 .env（MinIO 预签名 URL 需要外部可达地址）
config:
	@HOST_IP=$$(ip route get 1 2>/dev/null | awk '{print $$7; exit}'); \
	if [ -z "$$HOST_IP" ]; then HOST_IP=$$(hostname -I 2>/dev/null | awk '{print $$1}'); fi; \
	if [ -z "$$HOST_IP" ]; then echo "WARN: 无法自动检测本机 IP，请手动设置 MINIO_PUBLIC_ENDPOINT"; HOST_IP="localhost"; fi; \
	if grep -q "^MINIO_PUBLIC_ENDPOINT=" .env 2>/dev/null; then \
		CURRENT=$$(grep "^MINIO_PUBLIC_ENDPOINT=" .env | cut -d= -f2-); \
		echo "MINIO_PUBLIC_ENDPOINT 已设置: $$CURRENT (跳过自动检测)"; \
	else \
		echo "MINIO_PUBLIC_ENDPOINT=http://$$HOST_IP:39000" >> .env; \
		echo "已自动检测本机 IP 并写入 .env: http://$$HOST_IP:39000"; \
	fi

# 加载 .env 文件并执行 Maven 命令（clean 强制重新编译，防止增量编译遗漏变更）
package:
	@set -a && source .env 2>/dev/null && set +a && mvn clean package

test:
	@set -a && source .env 2>/dev/null && set +a && mvn clean test

clean:
	@set -a && source .env 2>/dev/null && set +a && mvn clean

install:
	@set -a && source .env 2>/dev/null && set +a && mvn clean install

# 跳过测试快速打包
package-fast:
	@set -a && source .env 2>/dev/null && set +a && mvn clean package -DskipTests
