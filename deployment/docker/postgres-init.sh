#!/bin/sh
# Chạy một lần khi volume Postgres còn trống. Mỗi service một user và một DB riêng.
# User chỉ vào được DB của mình (PUBLIC mất quyền CONNECT).
set -eu

create_db() {
  db="$1"
  pw="$2"
  psql -v ON_ERROR_STOP=1 -v pw="$pw" --username "$POSTGRES_USER" --dbname postgres <<SQL
CREATE ROLE ${db} LOGIN PASSWORD :'pw';
CREATE DATABASE ${db} OWNER ${db};
REVOKE CONNECT ON DATABASE ${db} FROM PUBLIC;
GRANT CONNECT ON DATABASE ${db} TO ${db};
SQL
}

create_db identity "$IDENTITY_DB_PASSWORD"
create_db orders "$ORDER_DB_PASSWORD"
