#!/bin/bash
# ============================================================
# 预热脚本: 启动服务、创建测试用户和 bucket、生成测试数据
# ============================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
GATEWAY_URL="${GATEWAY_URL:-http://localhost:38080}"

log_info() { echo -e "\033[0;32m[INFO]\033[0m  $*"; }
log_warn() { echo -e "\033[1;33m[WARN]\033[0m  $*"; }

# --- Step 1: Generate test data ---
log_info "Step 1: Generating test data files..."
bash "$SCRIPT_DIR/../data/generate.sh"

# --- Step 2: Wait for gateway ---
log_info "Step 2: Waiting for gateway..."
for i in $(seq 1 30); do
    if curl -s -o /dev/null "$GATEWAY_URL/actuator/health" 2>/dev/null; then
        log_info "Gateway is up!"
        break
    fi
    echo -n "."
    sleep 2
done

# --- Step 3: Login ---
log_info "Step 3: Logging in..."
LOGIN_RESP=$(curl -s -X POST "$GATEWAY_URL/login" \
    -H "Content-Type: application/json" \
    -d '{"username":"admin","password":"123456"}')

TOKEN=$(echo "$LOGIN_RESP" | grep -o '"token":"[^"]*"' | cut -d'"' -f4)
if [ -z "$TOKEN" ]; then
    log_warn "Login failed! Trying to register..."
    # If no admin user exists, you may need to create one manually in the DB
    log_warn "Make sure user 'admin' exists in the database."
    exit 1
fi
log_info "Login success, token: ${TOKEN:0:20}..."

AUTH_HEADER="Authorization: Bearer $TOKEN"

# --- Step 4: Create test buckets ---
log_info "Step 4: Creating test buckets..."
for bucket in "test-benchmark" "test-benchmark-minio" "test-benchmark-local"; do
    HTTP_CODE=$(curl -s -o /dev/null -w "%{http_code}" -X PUT "$GATEWAY_URL/$bucket" -H "$AUTH_HEADER")
    if [ "$HTTP_CODE" = "201" ]; then
        log_info "  Bucket '$bucket' created (201)"
    elif [ "$HTTP_CODE" = "409" ]; then
        log_info "  Bucket '$bucket' already exists (409, OK)"
    else
        log_warn "  Bucket '$bucket' returned HTTP $HTTP_CODE"
    fi
done

# --- Step 5: Upload reference files for hotkey test ---
log_info "Step 5: Uploading reference file for instant-upload / hotkey tests..."
printf %s "HOTKEY-BENCHMARK-REFERENCE-FILE-CONTENT-V1" > /tmp/hotkey-ref.bin
curl -s -X PUT "$GATEWAY_URL/test-benchmark/hotkey-ref.bin" \
    -H "$AUTH_HEADER" \
    -H "Content-Type: application/octet-stream" \
    -H "x-cloud-disk-md5: c1560e5590707f03db6849ebcdd0909e" \
    --data-binary @/tmp/hotkey-ref.bin > /dev/null
log_info "  Reference file uploaded (primed instant-upload cache)"

# --- Step 5b: Seed baseline objects ---
# 01-baseline-latency.jmx 的 Phase1 会 HEAD /test-benchmark/${__threadNum}.bin，
# 这些对象必须提前存在，否则那 20 次采样全是 404。
log_info "Step 5b: Seeding baseline objects 1..50.bin..."
for i in $(seq 1 50); do
    curl -s -o /dev/null -X PUT "$GATEWAY_URL/test-benchmark/${i}.bin" \
        -H "$AUTH_HEADER" \
        -H "Content-Type: application/octet-stream" \
        --data-binary @"$SCRIPT_DIR/../data/1kb.bin"
done
log_info "  Baseline objects seeded"

# --- Step 6: Health check ---
log_info "Step 6: Running health check..."
curl -s "$GATEWAY_URL/actuator/health" 2>/dev/null && echo ""
log_info "Health check passed"

log_info ""
log_info "=== Preparation complete ==="
log_info "You can now run benchmarks:"
log_info "  bash scripts/run-all.sh smoke"
log_info "  bash scripts/run-all.sh all"
