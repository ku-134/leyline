#!/bin/sh
# 地脉服务端守护：每 60 秒做一次健康检查，探针不通或进程不在就重启
# 用法：sh run.sh   （环境变量 CLOUD_PORT / LEYLINE_INTERVAL 可选）

BASE_DIR=$(cd "$(dirname "$0")" && pwd)
SERVER="$BASE_DIR/cloud_server.py"
PORT="${CLOUD_PORT:-8080}"
LOG="${LEYLINE_LOG:-/home/cloud_server.log}"
GUARD_LOG="${LEYLINE_GUARD_LOG:-/home/leyline_guard.log}"
INTERVAL="${LEYLINE_INTERVAL:-60}"
URL="http://127.0.0.1:$PORT/api/ping"

touch "$LOG" 2>/dev/null
echo "[$(date '+%F %T')] guard start (port=$PORT interval=${INTERVAL}s)" >> "$GUARD_LOG"

while true; do
  ok=0
  code=""
  if pgrep -f "cloud_server.py" > /dev/null 2>&1; then
    code=$(curl -s -o /dev/null -w '%{http_code}' -m 3 -H 'X-VoidCloud-Probe: nahida' "$URL" 2>/dev/null)
    [ "$code" = "200" ] && ok=1
  fi
  if [ "$ok" -eq 0 ]; then
    pkill -f "cloud_server.py" 2>/dev/null
    sleep 1
    nohup python3 "$SERVER" >> "$LOG" 2>&1 &
    echo "[$(date '+%F %T')] restart (probe=${code:-none})" >> "$GUARD_LOG"
  fi
  sleep "$INTERVAL"
done