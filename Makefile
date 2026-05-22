SHELL := /bin/bash
.PHONY: package test clean install deploy

# 默认目标
all: package

# 加载 .env 文件并执行 Maven 命令
package:
	@set -a && source .env 2>/dev/null && set +a && mvn package

test:
	@set -a && source .env 2>/dev/null && set +a && mvn test

clean:
	@set -a && source .env 2>/dev/null && set +a && mvn clean

install:
	@set -a && source .env 2>/dev/null && set +a && mvn install

# 跳过测试快速打包
package-fast:
	@set -a && source .env 2>/dev/null && set +a && mvn package -DskipTests

# 清理并重新打包
rebuild: clean package
