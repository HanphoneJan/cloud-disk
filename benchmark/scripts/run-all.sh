#!/bin/bash
# ============================================================
# 一键批量运行所有 JMeter 基准测试
# ============================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
BENCHMARK_DIR="$(dirname "$SCRIPT_DIR")"

# --- JMeter discovery (cross-platform) ---
# Priority: JMETER_HOME env var → PATH lookup → hardcoded default
_DEFAULT_JMETER_HOME="/home/hanphone/.local/share/jmeter/apache-jmeter-5.6.3"

if [ -n "${JMETER_HOME:-}" ]; then
    # User explicitly set JMETER_HOME
    :
elif _found_jmeter="$(command -v jmeter 2>/dev/null || command -v jmeter.bat 2>/dev/null)"; then
    # Auto-discover from PATH: resolve symlinks to get install dir
    if [ -L "$_found_jmeter" ]; then
        _found_jmeter="$(readlink -f "$_found_jmeter")"
    fi
    JMETER_HOME="$(dirname "$(dirname "$_found_jmeter")")"
    echo "[INFO] Auto-discovered JMeter at: $JMETER_HOME"
else
    JMETER_HOME="$_DEFAULT_JMETER_HOME"
fi

case "$(uname -s 2>/dev/null)" in
    MINGW*|MSYS*|CYGWIN*)
        JMETER="${JMETER_HOME}/bin/jmeter.bat"
        export JMETER_HOME  # jmeter.bat needs this
        ;;
    *)
        JMETER="${JMETER_HOME}/bin/jmeter"
        ;;
esac

PROPERTIES="$BENCHMARK_DIR/config/test.properties"
JMX_DIR="$BENCHMARK_DIR/jmx"
REPORT_DIR="$BENCHMARK_DIR/reports"
TIMESTAMP=$(date +%Y%m%d-%H%M%S)

GATEWAY_URL="${GATEWAY_URL:-http://localhost:38080}"
HOST="${HOST:-localhost}"

# Colors
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m'

log_info()  { echo -e "${GREEN}[INFO]${NC}  $*"; }
log_warn()  { echo -e "${YELLOW}[WARN]${NC}  $*"; }
log_error() { echo -e "${RED}[ERROR]${NC} $*"; }

# ============================================================
# Pre-flight check
# ============================================================
check_prerequisites() {
    log_info "=== Pre-flight checks ==="

    if [ ! -f "$JMETER" ]; then
        log_error "JMeter not found at: $JMETER"
        log_error "Set JMETER_HOME or edit this script."
        exit 1
    fi
    log_info "JMeter: $JMETER"

    if ! curl -s -o /dev/null -w "%{http_code}" "$GATEWAY_URL/login" -H "Content-Type: application/json" -d "{\"username\":\"${TEST_USER:-admin}\",\"password\":\"${TEST_PASS:-123456}\"}" 2>/dev/null | grep -q "200"; then
        log_warn "Gateway health check failed at $GATEWAY_URL/login"
        log_warn "Make sure 'docker compose up -d' is running and credentials are correct!"
        echo -n "Continue anyway? [y/N] "
        read -r answer
        if [ "$answer" != "y" ] && [ "$answer" != "Y" ]; then
            exit 1
        fi
    else
        log_info "Gateway health check: OK"
    fi

    if [ ! -f "$PROPERTIES" ]; then
        log_error "Properties file not found: $PROPERTIES"
        exit 1
    fi

    for port in "${GATEWAY_PORT:-38080}" "${STORAGE_PORT:-38081}" "${METADATA_PORT:-38082}"; do
        code=$(curl -s -o /dev/null -w "%{http_code}" "http://${HOST}:${port}/actuator/health" 2>/dev/null || true)
        if [ "$code" = "200" ]; then
            log_info "Actuator :$port/actuator/health: OK"
        else
            log_warn "Actuator :$port/actuator/health returned HTTP $code"
        fi
    done
}

# ============================================================
# Run a single test
# ============================================================
run_test() {
    local test_name="$1"
    local jmx_file="$2"
    local extra_args="${3:-}"
    local report_subdir="$REPORT_DIR/${TIMESTAMP}/${test_name}"
    local jtl_file="$REPORT_DIR/${TIMESTAMP}/${test_name}.jtl"

    rm -rf "$report_subdir"
    mkdir -p "$report_subdir"

    log_info ""
    log_info "=== Running: $test_name ==="
    log_info "JMX: $jmx_file"
    log_info "JTL: $jtl_file"

    # Step 1: Run test (write JTL only, no inline report generation)
    # Note: JMeter 5.6.3 + JDK 21 works correctly with CSV JTL format.
    # HTTP timeouts prevent JMeter from hanging when the server is overwhelmed.
    $JMETER -n \
        -t "$jmx_file" \
        -q "$PROPERTIES" \
        -l "$jtl_file" \
        -Jhost="$HOST" \
        -Jjmeter.save.saveservice.assertion_results=none \
        -Jjmeter.save.saveservice.print_field_names=true \
        -Jjmeter.save.saveservice.output_format=csv \
        -Jhttpsampler.connect_timeout=10000 \
        -Jhttpsampler.response_timeout=60000 \
        $extra_args

    local test_rc=$?

    # Step 2: Sanitize JTL — JMeter 5.2.1 Response Assertion writes multi-line
    # failure messages that break CSV parsing during report generation.
    # Use Python csv module to re-serialize with embedded newlines collapsed.
    local clean_jtl="${jtl_file}.clean"
    python3 -c "
import csv, sys
with open('$jtl_file', 'r') as f_in, open('$clean_jtl', 'w') as f_out:
    reader = csv.reader(f_in)
    writer = csv.writer(f_out)
    for row in reader:
        writer.writerow([c.replace('\n', ' | ').replace('\r', '') for c in row])
" 2>/dev/null || { cp "$jtl_file" "$clean_jtl"; }

    # Step 3: Generate HTML report from cleaned JTL
    if [ $test_rc -eq 0 ] && [ -s "$clean_jtl" ]; then
        log_info "Generating HTML report..."
        $JMETER -g "$clean_jtl" -o "$report_subdir" 2>&1 || true
        if [ -f "$report_subdir/index.html" ]; then
            log_info "$test_name: PASSED (report: $report_subdir/index.html)"
        else
            log_warn "$test_name: test passed but report generation failed (JTL: $jtl_file)"
        fi
        rm -f "$clean_jtl"
    elif [ $test_rc -ne 0 ]; then
        log_error "$test_name: FAILED (exit code: $test_rc)"
    fi
}

# ============================================================
# Test suite
# ============================================================
run_smoke() {
    run_test "00-smoke" "$JMX_DIR/00-smoke-test.jmx"
}

run_baseline() {
    run_test "01-baseline" "$JMX_DIR/01-baseline-latency.jmx"
}

run_auth() {
    run_test "02-auth" "$JMX_DIR/02-auth-concurrency.jmx" \
        "-Jlogin.threads=200 -Jlogin.rampup=30 -Jauth.threads=500 -Jauth.rampup=30 -Jauth.loops=20"
}

run_upload() {
    run_test "03-upload" "$JMX_DIR/03-upload-small.jmx" \
        "-Jupload.threads=300 -Jupload.rampup=30 -Jupload.loops=5 -Jfile.size.kb=100"
}

run_multipart() {
    run_test "04-multipart" "$JMX_DIR/04-upload-multipart.jmx" \
        "-Jmultipart.threads=20 -Jmultipart.rampup=20 -Jmultipart.loops=2 -Jparts=2 -Jpart.size.kb=5120"
}

run_mixed() {
    run_test "05-mixed" "$JMX_DIR/05-metadata-mixed.jmx" \
        "-Jmixed.threads=500 -Jmixed.rampup=60 -Jmixed.loops=10"
}

run_hotkey() {
    local threads="${HOTKEY_THREADS:-500}"
    run_test "06-hotkey" "$JMX_DIR/06-hotkey-instant-upload.jmx" \
        "-Jhotkey.threads=${threads} -Jhotkey.rampup=20 -Jhotkey.loops=5"
}

run_soak() {
    run_test "07-soak" "$JMX_DIR/07-soak-endurance.jmx" \
        "-Jsoak.threads=200 -Jsoak.rampup=60 -Jduration=1800"
}

run_spike() {
    run_test "08-spike" "$JMX_DIR/08-spike-test.jmx" \
        "-Jspike.max=2000"
}

run_all() {
    log_info "=== Full Benchmark Suite ==="
    log_info "Start time: $(date)"
    log_info "Reports: $REPORT_DIR/${TIMESTAMP}/"

    run_smoke
    run_baseline
    run_auth
    run_upload
    run_multipart
    run_mixed
    run_hotkey
    run_soak
    run_spike

    log_info ""
    log_info "=== All tests complete ==="
    log_info "End time: $(date)"
    log_info "Reports: $REPORT_DIR/${TIMESTAMP}/"
}

# ============================================================
# Menu / CLI
# ============================================================
usage() {
    cat <<EOF
Usage: $0 [COMMAND]

Commands:
  all          Run all tests (default)
  smoke        Sanity check, 1 user
  baseline     Baseline latency (1→5→20→50 users)
  auth         JWT auth concurrency (500 users)
  upload       Small file upload + instant upload (300 users)
  multipart    Large file multipart upload (20 users × 10 parts)
  mixed        Mixed metadata workload (500 users)
  hotkey       HotKeyUtil sharding validation (1000 users)
  soak         Endurance test (200 users, 30 min)
  spike        Spike/burst test (10→2000→10 users)
  list         List available tests

Environment:
  JMETER_HOME  Path to JMeter installation
  GATEWAY_URL  Gateway URL (default: http://localhost:38080)
  HOST         Target host (default: localhost)

Examples:
  $0 all                    # Run everything
  $0 smoke                  # Quick sanity check
  GATEWAY_URL=http://192.168.1.100:38080 $0 auth  # Remote test
EOF
}

case "${1:-all}" in
    all)       check_prerequisites; run_all ;;
    smoke)     check_prerequisites; run_smoke ;;
    baseline)  check_prerequisites; run_baseline ;;
    auth)      check_prerequisites; run_auth ;;
    upload)    check_prerequisites; run_upload ;;
    multipart) check_prerequisites; run_multipart ;;
    mixed)     check_prerequisites; run_mixed ;;
    hotkey)    check_prerequisites; run_hotkey ;;
    soak)      check_prerequisites; run_soak ;;
    spike)     check_prerequisites; run_spike ;;
    list)      echo "Available tests: all smoke baseline auth upload multipart mixed hotkey soak spike" ;;
    -h|--help) usage ;;
    *)         echo "Unknown command: $1"; usage; exit 1 ;;
esac
