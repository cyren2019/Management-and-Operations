#!/usr/bin/env bash
# 启动经营管家开发环境：Docker Compose 拉起 PostgreSQL、Redis、后端与 Vite 前端。
# 用法：./scripts/start.sh [--skip-build] [--force-build] [--no-frontend] [--no-db]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
RUN_DIR="$ROOT_DIR/.run"
COMPOSE_FILE="$ROOT_DIR/docker-compose.yml"
FAILURE_LOG="$RUN_DIR/start-failure.log"

case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*)
    echo "检测到 Windows Shell。Windows 请使用 PowerShell 脚本："
    echo "  powershell -ExecutionPolicy Bypass -File scripts/start.ps1"
    exit 1
    ;;
esac

SKIP_BUILD=0
FORCE_BUILD=0
NO_FRONTEND=0
NO_DB=0

usage() {
  cat <<'EOF'
用法: ./scripts/start.sh [选项]

  --skip-build     不重建镜像，直接启动已有镜像
  --force-build    忽略缓存，强制重建后端与前端镜像
  --no-frontend    只启动数据库、Redis 与后端
  --no-db          不启动 Compose 数据库，连接 dev.env 或环境变量中的现有数据库
  -h, --help       显示帮助
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    --skip-build) SKIP_BUILD=1 ;;
    --force-build) FORCE_BUILD=1 ;;
    --no-frontend) NO_FRONTEND=1 ;;
    --no-db) NO_DB=1 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "未知参数: $1" >&2; usage >&2; exit 2 ;;
  esac
  shift
done

if [ "$SKIP_BUILD" -eq 1 ] && [ "$FORCE_BUILD" -eq 1 ]; then
  echo "--skip-build 与 --force-build 不能同时使用" >&2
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

fail() {
  local message="$1"
  trap - EXIT
  mkdir -p "$RUN_DIR"
  {
    echo "===== 启动失败 $(date '+%Y-%m-%d %H:%M:%S') ====="
    echo "错误：$message"
    echo
    if command -v docker >/dev/null 2>&1; then
      echo "Docker：$(docker --version 2>&1 || true)"
      echo
      echo "---- docker compose ps ----"
      docker compose -f "$COMPOSE_FILE" ps 2>&1 || true
      echo
      echo "---- docker compose logs（末尾 80 行）----"
      docker compose -f "$COMPOSE_FILE" logs --no-color --tail 80 2>&1 || true
    fi
  } > "$FAILURE_LOG"
  echo "" >&2
  echo "启动失败：$message" >&2
  echo "故障信息已保存到 $FAILURE_LOG" >&2
  exit 1
}
trap 'fail "启动失败（exit $?）"' EXIT

load_env "$SCRIPT_DIR/dev.env"

DB_CONTAINER="${OPS_DB_CONTAINER:-ops-db}"
DB_PORT="${OPS_DB_PORT:-55433}"
DB_NAME="${OPS_DB_NAME:-ops}"
DB_USER="${OPS_DB_USER:-postgres}"
DB_PASSWORD="${OPS_DB_PASSWORD:-postgres}"
BACKEND_PORT="${OPS_BACKEND_PORT:-10080}"
FRONTEND_PORT="${OPS_FRONTEND_PORT:-8089}"
BOOTSTRAP_USER="${OPS_BOOTSTRAP_ADMIN_USERNAME:-admin}"
BOOTSTRAP_DISPLAY_NAME="${OPS_BOOTSTRAP_ADMIN_DISPLAY_NAME:-系统管理员}"
RATE_LIMIT_STORE="${OPS_RATE_LIMIT_STORE:-redis}"
CHECKS_ENABLED="${OPS_CHECKS_ENABLED:-false}"

mkdir -p "$RUN_DIR"
rm -f "$FAILURE_LOG"

command -v docker >/dev/null 2>&1 || fail "未找到 docker：请安装并启动 Docker Desktop / Docker Engine"
docker info >/dev/null 2>&1 || fail "Docker 引擎未运行：请启动 Docker Desktop，等状态显示 Running 后重试"
docker compose version >/dev/null 2>&1 || fail "docker compose 不可用：请升级 Docker Desktop"
[ -f "$COMPOSE_FILE" ] || fail "未找到 docker-compose.yml"

echo "Docker 检查通过：$(docker --version)"

stop_legacy_pid "$RUN_DIR/frontend.pid" "前端"
stop_legacy_pid "$RUN_DIR/backend.pid" "后端"

PASSWORD_FILE="$RUN_DIR/admin-password.txt"
BOOTSTRAP_PASSWORD="${OPS_BOOTSTRAP_ADMIN_PASSWORD:-}"
GENERATED_PASSWORD=0
if [ -z "$BOOTSTRAP_PASSWORD" ]; then
  if [ -f "$PASSWORD_FILE" ]; then
    BOOTSTRAP_PASSWORD="$(cat "$PASSWORD_FILE")"
  else
    raw="$(LC_ALL=C tr -dc 'A-Za-z0-9' </dev/urandom 2>/dev/null | head -c 12 || true)"
    if [ -z "$raw" ]; then
      raw="$(date +%s%N 2>/dev/null | tail -c 13 || echo "$RANDOM$RANDOM")"
    fi
    BOOTSTRAP_PASSWORD="Aa1!${raw}"
    printf '%s' "$BOOTSTRAP_PASSWORD" > "$PASSWORD_FILE"
    chmod 600 "$PASSWORD_FILE" 2>/dev/null || true
    GENERATED_PASSWORD=1
  fi
fi

migrate_legacy_db() {
  local new_volume="ops_pgdata" project legacy_volume
  if ! docker inspect "$DB_CONTAINER" >/dev/null 2>&1; then
    return 0
  fi
  project="$(docker inspect "$DB_CONTAINER" --format '{{index .Config.Labels "com.docker.compose.project"}}' 2>/dev/null || true)"
  if [ "$project" = "opsdev" ]; then
    return 0
  fi

  if docker volume inspect "$new_volume" >/dev/null 2>&1; then
    if docker run --rm -v "$new_volume:/to:ro" alpine:3.20 sh -c 'test -f /to/PG_VERSION' >/dev/null 2>&1; then
      echo "命名卷 $new_volume 已存在且有数据，移除旧的数据库容器 $DB_CONTAINER ..."
      docker rm -f "$DB_CONTAINER" >/dev/null 2>&1 || true
      return 0
    fi
    echo "命名卷 $new_volume 存在但为空，重新从旧容器迁移 ..."
  fi

  echo "检测到旧数据库容器 $DB_CONTAINER，迁移数据到命名卷 $new_volume ..."
  legacy_volume="$(docker inspect "$DB_CONTAINER" --format '{{range .Mounts}}{{if eq .Destination "/var/lib/postgresql/data"}}{{.Name}}{{end}}{{end}}' 2>/dev/null || true)"
  [ -n "$legacy_volume" ] || fail "无法读取旧数据库容器 $DB_CONTAINER 的数据卷"

  docker stop "$DB_CONTAINER" >/dev/null 2>&1 || true
  if ! docker volume inspect "$new_volume" >/dev/null 2>&1; then
    docker volume create --label com.docker.compose.project=opsdev \
      --label com.docker.compose.volume=pgdata "$new_volume" >/dev/null
  fi
  if ! docker run --rm -v "$legacy_volume:/from:ro" -v "$new_volume:/to" alpine:3.20 sh -c 'cp -a /from/. /to/'; then
    fail "旧数据库数据复制失败"
  fi
  if ! docker run --rm -v "$new_volume:/to:ro" alpine:3.20 sh -c 'test -f /to/PG_VERSION'; then
    fail "新数据库卷校验失败（未找到 PG_VERSION）"
  fi
  docker rm -f "$DB_CONTAINER" >/dev/null 2>&1 || true
  echo "旧数据库迁移完成；原匿名卷保留作为备份。"
}

if [ "$NO_DB" -eq 0 ]; then
  migrate_legacy_db
fi

export OPS_DB_CONTAINER="$DB_CONTAINER"
export OPS_DB_NAME="$DB_NAME"
export OPS_DB_USER="$DB_USER"
export OPS_DB_PASSWORD="$DB_PASSWORD"
export OPS_DB_PORT="$DB_PORT"
export OPS_BACKEND_PORT="$BACKEND_PORT"
export OPS_FRONTEND_PORT="$FRONTEND_PORT"
export OPS_BOOTSTRAP_ADMIN_ENABLED="true"
export OPS_BOOTSTRAP_ADMIN_USERNAME="$BOOTSTRAP_USER"
export OPS_BOOTSTRAP_ADMIN_PASSWORD="$BOOTSTRAP_PASSWORD"
export OPS_BOOTSTRAP_ADMIN_DISPLAY_NAME="$BOOTSTRAP_DISPLAY_NAME"
export OPS_RATE_LIMIT_STORE="$RATE_LIMIT_STORE"
export OPS_CHECKS_ENABLED="$CHECKS_ENABLED"

if [ "$NO_DB" -eq 1 ]; then
  if [ -n "${OPS_DB_URL:-}" ]; then
    export DB_URL="$OPS_DB_URL"
  else
    export DB_URL="jdbc:postgresql://host.docker.internal:$DB_PORT/$DB_NAME"
  fi
  echo "使用外部数据库：$DB_URL"
else
  export DB_URL="jdbc:postgresql://postgres:5432/$DB_NAME"
fi

COMPOSE=(docker compose -f "$COMPOSE_FILE")
BUILD_FLAG=(--build)
if [ "$SKIP_BUILD" -eq 1 ]; then
  BUILD_FLAG=(--no-build)
fi

if [ "$FORCE_BUILD" -eq 1 ]; then
  echo "强制重建镜像 ..."
  "${COMPOSE[@]}" build --no-cache
fi

if [ "$NO_DB" -eq 1 ]; then
  echo "启动 Redis ..."
  "${COMPOSE[@]}" up -d --wait --wait-timeout 120 redis
  if [ "$NO_FRONTEND" -eq 1 ]; then
    echo "启动后端（外部数据库）..."
    "${COMPOSE[@]}" up -d --no-deps --wait --wait-timeout 300 "${BUILD_FLAG[@]}" backend
  else
    echo "启动后端与前端（外部数据库）..."
    "${COMPOSE[@]}" up -d --no-deps --wait --wait-timeout 300 "${BUILD_FLAG[@]}" backend frontend
  fi
else
  if [ "$NO_FRONTEND" -eq 1 ]; then
    "${COMPOSE[@]}" stop frontend >/dev/null 2>&1 || true
  fi
  SERVICES=(postgres redis backend)
  if [ "$NO_FRONTEND" -eq 0 ]; then
    SERVICES+=(frontend)
  fi
  echo "构建并启动 Compose 服务：${SERVICES[*]}"
  "${COMPOSE[@]}" up -d --wait --wait-timeout 300 "${BUILD_FLAG[@]}" "${SERVICES[@]}"
fi

trap - EXIT

echo ""
echo "经营管家开发环境已启动"
echo "  前端      http://127.0.0.1:$FRONTEND_PORT"
echo "  后端      http://127.0.0.1:$BACKEND_PORT"
echo "  数据库    127.0.0.1:$DB_PORT/$DB_NAME"
echo "  管理员    $BOOTSTRAP_USER"
if [ "$GENERATED_PASSWORD" -eq 1 ]; then
  echo "  初始密码  $BOOTSTRAP_PASSWORD  (已保存到 $PASSWORD_FILE)"
elif [ -f "$PASSWORD_FILE" ]; then
  echo "  初始密码  见 $PASSWORD_FILE（仅库中无用户时生效）"
fi
echo "  停止      ./scripts/stop.sh"
echo "  日志      docker compose logs -f backend"
