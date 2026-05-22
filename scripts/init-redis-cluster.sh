#!/bin/sh
# Redis Cluster 初始化脚本
# 在所有 6 个 Redis 实例就绪后创建集群

echo "Waiting for all Redis nodes to be ready..."
for host in redis-7000 redis-7001 redis-7002 redis-7003 redis-7004 redis-7005; do
  echo "  checking $host..."
  until redis-cli -h $host -p 6379 ping 2>/dev/null; do
    sleep 1
  done
done

echo "All Redis nodes ready. Creating cluster..."
echo "yes" | redis-cli --cluster create \
  redis-7000:6379 \
  redis-7001:6379 \
  redis-7002:6379 \
  redis-7003:6379 \
  redis-7004:6379 \
  redis-7005:6379 \
  --cluster-replicas 1

echo "Waiting for cluster to stabilize..."
sleep 3

echo "Cluster info:"
redis-cli -h redis-7000 -p 6379 cluster info

echo "Cluster nodes:"
redis-cli -h redis-7000 -p 6379 cluster nodes

echo "Redis Cluster setup complete!"
