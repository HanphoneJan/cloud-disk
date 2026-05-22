SHELL := /bin/bash
.PHONY: package test clean install deploy

# 默认目标
all: package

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
