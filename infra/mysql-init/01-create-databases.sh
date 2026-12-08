#!/bin/bash
# Runs once, when the MySQL data volume is first created.
# MYSQL_ROOT_PASSWORD and MYSQL_USER are available as container environment variables.
set -e

mysql -u root -p"$MYSQL_ROOT_PASSWORD" <<EOF
CREATE DATABASE IF NOT EXISTS inventory_db CHARACTER SET utf8mb4;
GRANT ALL PRIVILEGES ON inventory_db.* TO '${MYSQL_USER}'@'%';
-- booking_db is added by the booking-service developer in this same file.
FLUSH PRIVILEGES;
EOF