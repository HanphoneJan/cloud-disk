#!/bin/bash
# MySQL 主从复制初始化脚本（幂等）
set -e

echo "Waiting for MySQL master to be ready..."
until mysqladmin ping -h mysql -u root -proot123 --silent 2>/dev/null; do
  sleep 2
done

echo "Waiting for MySQL slave to be ready..."
until mysqladmin ping -h mysql-slave -u root -proot123 --silent 2>/dev/null; do
  sleep 2
done

# 幂等检查：如果复制已运行则跳过
echo "Checking if replication is already configured..."
SLAVE_STATUS=$(mysql -h mysql-slave -u root -proot123 -e "SHOW SLAVE STATUS\G" 2>/dev/null)
IO_RUNNING=$(echo "$SLAVE_STATUS" | grep "Slave_IO_Running:" | awk '{print $2}')
SQL_RUNNING=$(echo "$SLAVE_STATUS" | grep "Slave_SQL_Running:" | awk '{print $2}')

if [ "$IO_RUNNING" = "Yes" ] && [ "$SQL_RUNNING" = "Yes" ]; then
  echo "Replication already running (IO: Yes, SQL: Yes). Skipping setup."
  exit 0
fi

echo "Replication not running (IO: $IO_RUNNING, SQL: $SQL_RUNNING). Setting up..."

echo "Creating replication user on master..."
mysql -h mysql -u root -proot123 -e "
  CREATE USER IF NOT EXISTS 'repl'@'%' IDENTIFIED WITH mysql_native_password BY 'repl123';
  GRANT REPLICATION SLAVE, REPLICATION CLIENT ON *.* TO 'repl'@'%';
  FLUSH PRIVILEGES;
"

echo "Getting master status..."
MASTER_STATUS=$(mysql -h mysql -u root -proot123 -e "SHOW MASTER STATUS\G" 2>/dev/null)
MASTER_LOG_FILE=$(echo "$MASTER_STATUS" | grep 'File:' | awk '{print $2}')
MASTER_LOG_POS=$(echo "$MASTER_STATUS" | grep 'Position:' | awk '{print $2}')

echo "Master log file: $MASTER_LOG_FILE, position: $MASTER_LOG_POS"

if [ -z "$MASTER_LOG_FILE" ]; then
  echo "ERROR: Could not get master status"
  exit 1
fi

echo "Configuring slave..."
mysql -h mysql-slave -u root -proot123 -e "
  STOP SLAVE;
  CHANGE MASTER TO
    MASTER_HOST='mysql',
    MASTER_USER='repl',
    MASTER_PASSWORD='repl123',
    MASTER_LOG_FILE='$MASTER_LOG_FILE',
    MASTER_LOG_POS=$MASTER_LOG_POS;
  START SLAVE;
"

sleep 2

# 带重试的复制状态验证（IO 线程可能需要 Connecting → Yes 的转换时间）
echo "Verifying replication status..."
for i in 1 2 3 4 5; do
  STATUS=$(mysql -h mysql-slave -u root -proot123 -e "SHOW SLAVE STATUS\G" 2>/dev/null)
  IO_RUNNING=$(echo "$STATUS" | grep "Slave_IO_Running:" | awk '{print $2}')
  SQL_RUNNING=$(echo "$STATUS" | grep "Slave_SQL_Running:" | awk '{print $2}')

  echo "Attempt $i: IO=$IO_RUNNING, SQL=$SQL_RUNNING"

  if [ "$IO_RUNNING" = "Yes" ] && [ "$SQL_RUNNING" = "Yes" ]; then
    echo "Replication setup complete!"
    exit 0
  fi

  if [ "$IO_RUNNING" = "No" ] || [ "$IO_RUNNING" = "" ]; then
    LAST_IO_ERROR=$(echo "$STATUS" | grep "Last_IO_Error:" | sed 's/.*Last_IO_Error: //')
    if [ -n "$LAST_IO_ERROR" ]; then
      echo "IO error detected: $LAST_IO_ERROR"
    fi
  fi

  sleep 3
done

# 5 次重试后仍失败
echo ""
echo "ERROR: Slave IO thread failed to start after 5 retries."
echo "Common causes:"
echo "  1. Network: slave can't reach master on 'mysql:3306'"
echo "  2. Auth: repl user uses caching_sha2_password (requires SSL)"
echo "  3. Binlog: MASTER_LOG_FILE/MASTER_LOG_POS mismatch"
echo ""
echo "Manual fix:"
echo "  docker compose run --rm mysql-replication-init"
echo "  # Or connect to slave:"
echo "  docker exec -it cloud-disk-mysql-slave mysql -uroot -proot123"
echo "  > STOP SLAVE;"
echo "  > CHANGE MASTER TO MASTER_HOST='mysql', MASTER_USER='repl', MASTER_PASSWORD='repl123';"
echo "  > START SLAVE;"
exit 1
