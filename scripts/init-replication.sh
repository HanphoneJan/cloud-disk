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
mysql -h mysql -u root -proot123 -e "
  CREATE USER IF NOT EXISTS 'repl'@'%' IDENTIFIED BY 'repl123';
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

echo "Checking slave status..."
sleep 3
mysql -h mysql-slave -u root -proot123 -e "SHOW SLAVE STATUS\G" 2>/dev/null | grep -E "Slave_IO_Running|Slave_SQL_Running|Last_Error"

echo "Replication setup complete!"
