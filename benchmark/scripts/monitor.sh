#!/bin/bash
# ============================================================
# 服务端监控脚本 (需在运行 JMeter 的同时打开另一个终端执行)
# 收集 docker stats, Redis Cluster info, JVM metrics
# ============================================================
set -euo pipefail
DURATION="${1:-300}"
OUTPUT_DIR="${2:-./reports/monitor-$(date +%Y%m%d-%H%M%S)}"
mkdir -p "$OUTPUT_DIR"

log_info() { echo -e "\033[0;32m[MONITOR]\033[0m $*"; }

log_info "Monitoring for ${DURATION} seconds, output: $OUTPUT_DIR"
log_info "Run this in parallel with JMeter tests."

# --- Docker stats (CPU/Memory) ---
log_info "Collecting docker stats..."
docker stats --no-stream --format "table {{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}\t{{.NetIO}}\t{{.BlockIO}}" \
    > "$OUTPUT_DIR/docker-stats-snapshot.txt" 2>/dev/null || true

# Periodic docker stats
for i in $(seq 1 "$((DURATION / 10))"); do
    echo "=== $(date +%H:%M:%S) ===" >> "$OUTPUT_DIR/docker-stats.log"
    docker stats --no-stream --format "{{.Name}}: CPU={{.CPUPerc}} MEM={{.MemUsage}}" 2>/dev/null >> "$OUTPUT_DIR/docker-stats.log" || true
    sleep 10
done &

# --- Redis Cluster info ---
log_info "Collecting Redis Cluster info..."
for port in 37000 37001 37002 37003 37004 37005; do
    echo "=== Node :$port ===" >> "$OUTPUT_DIR/redis-info.txt"
    redis-cli -p "$port" INFO CPU 2>/dev/null >> "$OUTPUT_DIR/redis-info.txt" || true
    redis-cli -p "$port" INFO Stats 2>/dev/null >> "$OUTPUT_DIR/redis-info.txt" || true
done

# --- MySQL status ---
log_info "Collecting MySQL status..."
docker exec cloud-disk-mysql mysql -uroot -proot123 -e "SHOW STATUS LIKE '%Threads%'; SHOW STATUS LIKE '%Questions%'; SHOW STATUS LIKE '%Slow%';" 2>/dev/null \
    > "$OUTPUT_DIR/mysql-status.txt" || true

# --- JVM / HTTP via Prometheus actuator ---
log_info "Collecting Prometheus metrics (38080/38081/38082)..."
: > "$OUTPUT_DIR/jvm-metrics.txt"
for svc in 38080 38081 38082; do
    curl -s "http://localhost:$svc/actuator/prometheus" > "$OUTPUT_DIR/prometheus-$svc.txt" 2>/dev/null || true
    grep -E '^(jvm_memory_used_bytes|jvm_gc_pause_seconds|process_cpu_usage|process_uptime_seconds|http_server_requests_seconds|hikaricp_connections)' \
        "$OUTPUT_DIR/prometheus-$svc.txt" 2>/dev/null | sed "s/^/[port=$svc] /" >> "$OUTPUT_DIR/jvm-metrics.txt" || true
done

wait
log_info "Monitoring complete."
log_info "Key files: docker-stats.log, redis-info.txt, mysql-status.txt, jvm-metrics.txt, prometheus-3808{0,1,2}.txt"
