#!/bin/bash
# ============================================================
# Generate test data files of various sizes
# ============================================================
set -euo pipefail

DATA_DIR="$(cd "$(dirname "$0")" && pwd)"
echo "=== Generating test files in $DATA_DIR ==="

# Small files for upload throughput testing
dd if=/dev/urandom of="$DATA_DIR/1kb.bin"   bs=1024 count=1      2>/dev/null
dd if=/dev/urandom of="$DATA_DIR/10kb.bin"  bs=1024 count=10     2>/dev/null
dd if=/dev/urandom of="$DATA_DIR/100kb.bin" bs=1024 count=100    2>/dev/null
dd if=/dev/urandom of="$DATA_DIR/1mb.bin"   bs=1M   count=1      2>/dev/null
dd if=/dev/urandom of="$DATA_DIR/5mb.bin"   bs=1M   count=5      2>/dev/null
dd if=/dev/urandom of="$DATA_DIR/10mb.bin"  bs=1M   count=10     2>/dev/null

# Large file for multipart upload (100MB, split into 10 x 10MB parts)
dd if=/dev/urandom of="$DATA_DIR/100mb.bin" bs=1M count=100 2>/dev/null

# Generate unique file content for each virtual user (to avoid instant upload cache hit)
# We'll create 100 pre-generated unique 1KB files
echo "Generating 100 unique 1KB files..."
mkdir -p "$DATA_DIR/unique"
for i in $(seq 1 100); do
    echo "file-$i-$(date +%s%N)" | dd of="$DATA_DIR/unique/1kb-$i.bin" bs=1024 count=1 2>/dev/null
done

# Generate users.csv for parameterized tests
cat > "$DATA_DIR/users.csv" << 'CSVEOF'
username,password
admin,admin123
testuser1,test123
testuser2,test123
CSVEOF

echo "=== Test data generation complete ==="
ls -lh "$DATA_DIR"/*.bin 2>/dev/null
echo "---"
ls -lh "$DATA_DIR"/users.csv 2>/dev/null
