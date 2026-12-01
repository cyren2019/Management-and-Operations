#!/usr/bin/env bash
# 停止经营管家开发环境。
# 用法：./scripts/stop.sh [--keep-db|--remove-db]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
RUN_DIR="$ROOT_DIR/.run"

case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*)
    echo "检测到 Windows Shell。Windows 请使用 PowerShell 脚本："
    echo "  powershell -ExecutionPolicy Bypass -File scripts/stop.ps1"
    exit 1
    ;;
esac

KEEP_DB=0
REMOVE_DB=0

usage() {
  cat <<'EOF'
用法: ./scripts/stop.sh [选项]

  --keep-db     保留数据库容器运行
  --remove-db   停止并删除数据库容器（会清空开发数据），同时删除 .run/admin-password.txt
  -h, --help    显示帮助
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    --keep-db) KEEP_DB=1 ;;
    --remove-db) REMOVE_DB=1 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "未知参数: $1" >&2; usage >&2; exit 2 ;;
  esac
  shift
done

if [ "$KEEP_DB" -eq 1 ] && [ "$REMOVE_DB" -eq 1 ]; then
  echo "--keep-db 与 --remove-db 不能同时使用" >&2
  exit 2
fi

load_env() {
  local file="$1" line key value
  [ -f "$file" ] || return 0
  while IFS= read -r line || [ -n "$line" ]; do
    line="${line%$'\r'}"
    case "$line" in
      ''|\#*) continue ;;
    esac
    key="${line%%=*}"
    value="${line#*=}"
    key="$(printf '%s' "$key" | tr -d '[:space:]')"
    value="${value#"${value%%[![:space:]]*}"}"
    value="${value%"${value##*[![:space:]]}"}"
    value="${value%\"}"; value="${value#\"}"
    value="${value%\'}"; value="${value#\'}"
    case "$key" in
      ''|*[!A-Za-z0-9_]*) continue ;;
    esac
    if [ -z "${!key:-}" ]; then
      export "$key=$value"
    fi
  done < "$file"
}

read_pid() {
  local file="$1"
  [ -f "$file" ] || return 1
  local pid
  pid="$(tr -dc '0-9' < "$file")"
  [ -n "$pid" ] || return 1
  printf '%s' "$pid"
}

stop_from_pid_file() {
  local file="$1" name="$2" pid i
  if ! pid="$(read_pid "$file")"; then
    echo "$name 未在运行（无 PID 文件）"
    rm -f "$file"
    return 0
  fi
  if ! kill -0 "$pid" 2>/dev/null; then
    echo "$name 未在运行（PID $pid 已退出）"
    rm -f "$file"
    return 0
  fi
  echo "停止 $name (PID $pid) ..."
  kill -- "-$pid" 2>/dev/null || kill "$pid" 2>/dev/null || true
  for i in $(seq 1 20); do
    kill -0 "$pid" 2>/dev/null || break
    sleep 0.5
  done
  if kill -0 "$pid" 2>/dev/null; then
    kill -9 -- "-$pid" 2>/dev/null || kill -9 "$pid" 2>/dev/null || true
  fi
  rm -f "$file"
}

load_env "$SCRIPT_DIR/dev.env"
DB_CONTAINER="${OPS_DB_CONTAINER:-ops-db}"

[ -d "$RUN_DIR" ] || echo "未找到 .run 目录，可能尚未启动。"

stop_from_pid_file "$RUN_DIR/frontend.pid" "前端"
stop_from_pid_file "$RUN_DIR/backend.pid" "后端"

if [ "$KEEP_DB" -eq 1 ]; then
  echo "保留数据库容器 $DB_CONTAINER"
elif [ "$REMOVE_DB" -eq 1 ]; then
  if command -v docker >/dev/null 2>&1; then
    echo "删除数据库容器 $DB_CONTAINER ..."
    docker rm -f "$DB_CONTAINER" >/dev/null 2>&1 || true
  fi
  rm -f "$RUN_DIR/admin-password.txt"
else
  if command -v docker >/dev/null 2>&1; then
    if docker inspect "$DB_CONTAINER" >/dev/null 2>&1; then
      echo "停止数据库容器 $DB_CONTAINER（数据保留）..."
      docker stop "$DB_CONTAINER" >/dev/null 2>&1 || true
    else
      echo "数据库容器 $DB_CONTAINER 不存在"
    fi
  fi
fi

echo "已停止。"
