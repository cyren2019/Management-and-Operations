#!/usr/bin/env bash
# 停止经营管家开发环境（Docker Compose）。
# 用法：./scripts/stop.sh [--keep-db|--remove-db]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
RUN_DIR="$ROOT_DIR/.run"
COMPOSE_FILE="$ROOT_DIR/docker-compose.yml"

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
  --remove-db   停止 Compose 并删除数据库数据卷（会清空开发数据），同时删除 .run/admin-password.txt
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

stop_legacy_pid() {
  local file="$1" name="$2" pid
  [ -f "$file" ] || return 0
  pid="$(tr -dc '0-9' < "$file" || true)"
  rm -f "$file"
  [ -n "$pid" ] || return 0
  if kill -0 "$pid" 2>/dev/null; then
    echo "停止旧的宿主机 $name 进程 (PID $pid) ..."
    kill -- "-$pid" 2>/dev/null || kill "$pid" 2>/dev/null || true
  fi
}

load_env "$SCRIPT_DIR/dev.env"
DB_CONTAINER="${OPS_DB_CONTAINER:-ops-db}"

command -v docker >/dev/null 2>&1 || {
  echo "未找到 docker：请安装并启动 Docker Desktop / Docker Engine。" >&2
  exit 1
}
docker compose version >/dev/null 2>&1 || {
  echo "docker compose 不可用：请升级 Docker Desktop。" >&2
  exit 1
}

stop_legacy_pid "$RUN_DIR/frontend.pid" "前端"
stop_legacy_pid "$RUN_DIR/backend.pid" "后端"

COMPOSE=(docker compose -f "$COMPOSE_FILE")

if [ "$KEEP_DB" -eq 1 ]; then
  echo "停止前端、后端与 Redis，保留数据库容器 ..."
  "${COMPOSE[@]}" stop backend frontend redis >/dev/null 2>&1 || true
  echo "数据库容器继续运行（数据保留）。"
elif [ "$REMOVE_DB" -eq 1 ]; then
  echo "停止并删除 Compose 容器 ..."
  "${COMPOSE[@]}" down --remove-orphans >/dev/null 2>&1 || true

  echo "删除数据库数据卷 ops_pgdata ..."
  docker volume rm ops_pgdata >/dev/null 2>&1 || true

  if docker inspect "$DB_CONTAINER" >/dev/null 2>&1; then
    project="$(docker inspect "$DB_CONTAINER" --format '{{index .Config.Labels "com.docker.compose.project"}}' 2>/dev/null || true)"
    if [ "$project" != "opsdev" ]; then
      docker rm -f "$DB_CONTAINER" >/dev/null 2>&1 || true
    fi
  fi

  rm -f "$RUN_DIR/admin-password.txt"
  echo "数据库数据已删除（附件与 Redis 数据卷保留）。"
else
  "${COMPOSE[@]}" down --remove-orphans >/dev/null 2>&1 || true
  echo "服务已停止，数据卷保留。"
fi
