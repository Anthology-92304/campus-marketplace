#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${TRADE_DB_URL:?请指定独立的交易联调 MySQL 库}"
: "${TRADE_DB_USER:?请设置数据库用户}"
: "${TRADE_DB_PASSWORD:?请设置数据库密码}"
: "${UM_ADMIN:?请指定联调管理员邮箱}"
: "${UM_ADMIN_PASSWORD:?请指定联调管理员密码}"

# Only the three server processes inherit the temporary credential.
export CAMPUS_KEY="${CAMPUS_KEY:-$(openssl rand -hex 32)}"
pids=()
stop_services() {
  trap - EXIT INT TERM
  for pid in "${pids[@]}"; do kill -TERM "$pid" 2>/dev/null || true; done
  wait || true
}
start() {
  local module="$1" profile="$2"
  local jars=("$module"/target/*.jar)
  if [[ ${#jars[@]} != 1 || ! -f "${jars[0]}" ]]; then
    echo "请先在 $module 执行 mvn clean package -DskipTests" >&2
    exit 1
  fi
  (
    cd "$module"
    if [[ "$module" != user-management ]]; then unset UM_ADMIN UM_ADMIN_PASSWORD CAMPUS_RECYCLE_KEY; fi
    if [[ "$module" != trade-backend ]]; then unset TRADE_DB_PASSWORD TRADE_DB_USER TRADE_DB_URL; fi
    exec java -jar "../${jars[0]}" --spring.profiles.active="$profile"
  ) &
  pids+=("$!")
}
trap stop_services EXIT
trap 'exit 130' INT TERM
start user-management local
start backend campus-local,campus
start trade-backend campus
while true; do
  for pid in "${pids[@]}"; do
    if ! kill -0 "$pid" 2>/dev/null; then
      echo "服务启动失败或已经退出，检查上方日志。" >&2
      exit 1
    fi
  done
  sleep 2
done
