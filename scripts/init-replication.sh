#!/bin/bash
# MySQL 主从复制初始化脚本
# 等待 master 和 slave 都就绪后执行

echo "Waiting for MySQL master to be ready..."
until mysqladmin ping -h mysql -u root -proot123 --silent 2>/dev/null; do
  sleep 2
done

echo "Waiting for MySQL slave to be ready..."
until mysqladmin ping -h mysql-slave -u root -proot123 --silent 2>/dev/null; do
  sleep 2
done

echo "Creating replication user on master..."
# MySQL 8.0 默认使用 caching_sha2_password，该插件要求 SSL 连接。
# 复制通道通常不配置 SSL，因此必须显式指定 WITH mysql_native_password。
mysql -h mysql -u root -proot123 -e "
  CREATE USER IF NOT EXISTS 'repl'@'%' IDENTIFIED WITH mysql_native_password BY 'repl123';
  GRANT REPLICATION SLAVE, REPLICATION CLIENT ON *.* TO 'repl'@'%';
  FLUSH PRIVILEGES;
"

# 验证 repl 用户使用了正确的认证插件
REPL_PLUGIN=$(mysql -h mysql -u root -proot123 -Ns -e "
  SELECT plugin FROM mysql.user WHERE user='repl' AND host='%';
" 2>/dev/null)

if [ "$REPL_PLUGIN" != "mysql_native_password" ]; then
  echo "WARNING: repl user auth plugin is '$REPL_PLUGIN', expected 'mysql_native_password'"
  echo "Fixing: recreating repl user with mysql_native_password..."
  mysql -h mysql -u root -proot123 -e "
    DROP USER IF EXISTS 'repl'@'%';
    CREATE USER 'repl'@'%' IDENTIFIED WITH mysql_native_password BY 'repl123';
    GRANT REPLICATION SLAVE, REPLICATION CLIENT ON *.* TO 'repl'@'%';
    FLUSH PRIVILEGES;
  "
fi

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

echo "Waiting for replication to establish..."
sleep 3

# 验证复制状态：IO 和 SQL 线程都必须为 Yes
IO_RUNNING=$(mysql -h mysql-slave -u root -proot123 -Ns -e "SHOW SLAVE STATUS\G" 2>/dev/null | grep "Slave_IO_Running:" | awk '{print $2}')
SQL_RUNNING=$(mysql -h mysql-slave -u root -proot123 -Ns -e "SHOW SLAVE STATUS\G" 2>/dev/null | grep "Slave_SQL_Running:" | awk '{print $2}')
LAST_IO_ERROR=$(mysql -h mysql-slave -u root -proot123 -Ns -e "SHOW SLAVE STATUS\G" 2>/dev/null | grep "Last_IO_Error:" | sed 's/.*Last_IO_Error: //')

echo "IO_Running: $IO_RUNNING, SQL_Running: $SQL_RUNNING"

if [ "$IO_RUNNING" != "Yes" ]; then
  echo "ERROR: Slave IO thread is NOT running! Last IO Error: $LAST_IO_ERROR"
  echo ""
  echo "Common causes:"
  echo "  1. Network: slave can't reach master on 'mysql:3306'"
  echo "  2. Auth: repl user uses caching_sha2_password (requires SSL) — ensure mysql_native_password is used"
  echo "  3. Binlog: MASTER_LOG_FILE/MASTER_LOG_POS mismatch"
  echo ""
  echo "To fix manually, connect to slave and run:"
  echo "  STOP SLAVE;"
  echo "  CHANGE MASTER TO MASTER_USER='repl', MASTER_PASSWORD='repl123';"
  echo "  START SLAVE;"
  echo ""
  echo "Or re-run this script:"
  echo "  docker compose run --rm mysql-replication-init"
  exit 1
fi

if [ "$SQL_RUNNING" != "Yes" ]; then
  echo "ERROR: Slave SQL thread is NOT running!"
  exit 1
fi

echo "Replication setup complete!"
