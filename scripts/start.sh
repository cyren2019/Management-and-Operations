#!/usr/bin/env bash
# 启动经营管家开发环境：PostgreSQL 容器 + 后端 jar + Vite 前端。
# 用法：./scripts/start.sh [--skip-build] [--force-build] [--no-frontend] [--no-db]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
RUN_DIR="$ROOT_DIR/.run"
BACKEND_DIR="$ROOT_DIR/backend"
FRONTEND_DIR="$ROOT_DIR/frontend"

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

  --skip-build     跳过 Maven 打包，直接使用已有 jar
  --force-build    强制重新打包后端
  --no-frontend    只启动数据库与后端
  --no-db          不启动 Docker 数据库，连接 dev.env 中配置的现有数据库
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

stop_pid() {
  local pid="$1" name="$2"
  if ! kill -0 "$pid" 2>/dev/null; then
    return 0
  fi
  echo "停止 $name (PID $pid) ..."
  kill -- "-$pid" 2>/dev/null || kill "$pid" 2>/dev/null || true
  local i
  for i in $(seq 1 20); do
    kill -0 "$pid" 2>/dev/null || return 0
    sleep 0.5
  done
  kill -9 -- "-$pid" 2>/dev/null || kill -9 "$pid" 2>/dev/null || true
}

read_pid() {
  local file="$1"
  [ -f "$file" ] || return 1
  local pid
  pid="$(tr -dc '0-9' < "$file")"
  [ -n "$pid" ] || return 1
  printf '%s' "$pid"
}

port_in_use() {
  local port="$1"
  if command -v ss >/dev/null 2>&1; then
    ss -ltn "sport = :$port" 2>/dev/null | grep -q LISTEN
  elif command -v netstat >/dev/null 2>&1; then
    netstat -ltn 2>/dev/null | awk '{print $4}' | grep -Eq "[:.]$port$"
  else
    (exec 3<>"/dev/tcp/127.0.0.1/$port") >/dev/null 2>&1
  fi
}

tail_log() {
  local file="$1"
  if [ -f "$file" ]; then
    echo "---- $file (tail 30) ----" >&2
    tail -n 30 "$file" >&2 || true
  fi
}

wait_http() {
  local url="$1" pid="$2" name="$3" tries="$4" i
  for ((i = 1; i <= tries; i++)); do
    if curl -fsS --max-time 2 "$url" >/dev/null 2>&1; then
      return 0
    fi
    if ! kill -0 "$pid" 2>/dev/null; then
      break
    fi
    sleep 1
  done
  echo "$name 启动失败，日志：$RUN_DIR/$name.log" >&2
  tail_log "$RUN_DIR/$name.log"
  return 1
}

load_env "$SCRIPT_DIR/dev.env"

DB_CONTAINER="${OPS_DB_CONTAINER:-ops-db}"
DB_PORT="${OPS_DB_PORT:-55433}"
DB_NAME="${OPS_DB_NAME:-ops}"
DB_USER="${OPS_DB_USER:-postgres}"
DB_PASSWORD="${OPS_DB_PASSWORD:-postgres}"
BACKEND_PORT="${OPS_BACKEND_PORT:-10080}"
FRONTEND_PORT="${OPS_FRONTEND_PORT:-8089}"
FRONTEND_HOST="${OPS_FRONTEND_HOST:-127.0.0.1}"
BOOTSTRAP_USER="${OPS_BOOTSTRAP_ADMIN_USERNAME:-admin}"
BOOTSTRAP_DISPLAY_NAME="${OPS_BOOTSTRAP_ADMIN_DISPLAY_NAME:-系统管理员}"
ATTACHMENT_ROOT="${OPS_ATTACHMENT_ROOT:-$BACKEND_DIR/data/attachments}"

mkdir -p "$RUN_DIR"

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
export OPS_BOOTSTRAP_ADMIN_PASSWORD="$BOOTSTRAP_PASSWORD"

# ---------- 数据库 ----------
DB_CREATED=0
if [ "$NO_DB" -eq 0 ]; then
  if ! command -v docker >/dev/null 2>&1; then
    echo "未找到 docker。请启动 Docker，或使用 --no-db 连接现有数据库。" >&2
    exit 1
  fi
  if docker inspect "$DB_CONTAINER" >/dev/null 2>&1; then
    running="$(docker inspect -f '{{.State.Running}}' "$DB_CONTAINER")"
    if [ "$running" != "true" ]; then
      echo "启动数据库容器 $DB_CONTAINER ..."
      docker start "$DB_CONTAINER" >/dev/null
    else
      echo "数据库容器 $DB_CONTAINER 已在运行"
    fi
  else
    echo "创建数据库容器 $DB_CONTAINER (postgres:16-alpine) ..."
    docker run -d --name "$DB_CONTAINER" \
      -e "POSTGRES_PASSWORD=$DB_PASSWORD" \
      -e "POSTGRES_DB=$DB_NAME" \
      -p "${DB_PORT}:5432" \
      --restart unless-stopped \
      postgres:16-alpine >/dev/null
    DB_CREATED=1
  fi

  echo "等待数据库就绪 ..."
  ready=0
  for i in $(seq 1 40); do
    if docker exec "$DB_CONTAINER" pg_isready -U "$DB_USER" >/dev/null 2>&1; then
      ready=1
      break
    fi
    sleep 1
  done
  if [ "$ready" -ne 1 ]; then
    docker logs --tail 30 "$DB_CONTAINER" >&2 || true
    echo "数据库未在 40 秒内就绪" >&2
    exit 1
  fi
else
  echo "已跳过 Docker 数据库启动 (--no-db)"
fi

# ---------- 后端 ----------
BACKEND_PID_FILE="$RUN_DIR/backend.pid"
BACKEND_PID="$(read_pid "$BACKEND_PID_FILE" || true)"

if [ -n "$BACKEND_PID" ] && kill -0 "$BACKEND_PID" 2>/dev/null; then
  echo "后端已在运行 (PID $BACKEND_PID)"
else
  rm -f "$BACKEND_PID_FILE"
  if port_in_use "$BACKEND_PORT"; then
    echo "端口 $BACKEND_PORT 已被占用，请修改 OPS_BACKEND_PORT" >&2
    exit 1
  fi

  JAR="$BACKEND_DIR/target/ops-backend-0.1.0-SNAPSHOT.jar"
  SHOULD_BUILD=0
  if [ "$FORCE_BUILD" -eq 1 ]; then
    SHOULD_BUILD=1
  elif [ ! -f "$JAR" ]; then
    SHOULD_BUILD=1
  else
    newer="$(find "$BACKEND_DIR/src" "$BACKEND_DIR/pom.xml" "$ROOT_DIR/db/migration" \
      -newer "$JAR" -print -quit 2>/dev/null || true)"
    if [ -n "$newer" ]; then
      SHOULD_BUILD=1
    fi
  fi

  if [ "$SKIP_BUILD" -eq 0 ] && [ "$SHOULD_BUILD" -eq 1 ]; then
    echo "打包后端 ..."
    (
      cd "$BACKEND_DIR"
      if [ -x ./mvnw ]; then
        ./mvnw -q -DskipTests package
      else
        sh ./mvnw -q -DskipTests package
      fi
    )
  fi
  if [ ! -f "$JAR" ]; then
    echo "未找到 $JAR；请去掉 --skip-build 或先执行 mvnw package" >&2
    exit 1
  fi

  if ! command -v java >/dev/null 2>&1; then
    echo "未找到 java，请安装 JDK 21 并配置 PATH" >&2
    exit 1
  fi

  export DB_URL="jdbc:postgresql://127.0.0.1:$DB_PORT/$DB_NAME"
  export DB_USER="$DB_USER"
  export DB_PASSWORD="$DB_PASSWORD"
  export OPS_BOOTSTRAP_ADMIN_ENABLED="true"
  export OPS_BOOTSTRAP_ADMIN_USERNAME="$BOOTSTRAP_USER"
  export OPS_BOOTSTRAP_ADMIN_DISPLAY_NAME="$BOOTSTRAP_DISPLAY_NAME"
  export OPS_RATE_LIMIT_STORE="${OPS_RATE_LIMIT_STORE:-memory}"
  export OPS_CHECKS_ENABLED="${OPS_CHECKS_ENABLED:-false}"
  export OPS_ATTACHMENT_ROOT="$ATTACHMENT_ROOT"

  echo "启动后端 :$BACKEND_PORT ..."
  if command -v setsid >/dev/null 2>&1; then
    setsid java -jar "$JAR" --server.port="$BACKEND_PORT" >"$RUN_DIR/backend.log" 2>&1 &
  else
    nohup java -jar "$JAR" --server.port="$BACKEND_PORT" >"$RUN_DIR/backend.log" 2>&1 &
  fi
  BACKEND_PID=$!
  echo "$BACKEND_PID" > "$BACKEND_PID_FILE"

  if ! command -v curl >/dev/null 2>&1; then
    echo "未找到 curl，无法检查后端健康状态" >&2
  elif ! wait_http "http://127.0.0.1:$BACKEND_PORT/actuator/health" "$BACKEND_PID" "backend" 90; then
    stop_pid "$BACKEND_PID" "后端"
    rm -f "$BACKEND_PID_FILE"
    exit 1
  fi
fi

# ---------- 前端 ----------
if [ "$NO_FRONTEND" -eq 0 ]; then
  FRONTEND_PID_FILE="$RUN_DIR/frontend.pid"
  FRONTEND_PID="$(read_pid "$FRONTEND_PID_FILE" || true)"

  if [ -n "$FRONTEND_PID" ] && kill -0 "$FRONTEND_PID" 2>/dev/null; then
    echo "前端已在运行 (PID $FRONTEND_PID)"
  else
    rm -f "$FRONTEND_PID_FILE"
    if port_in_use "$FRONTEND_PORT"; then
      echo "端口 $FRONTEND_PORT 已被占用，请修改 OPS_FRONTEND_PORT" >&2
      exit 1
    fi

    if ! command -v node >/dev/null 2>&1; then
      echo "未找到 node，请安装 Node.js 20+" >&2
      exit 1
    fi
    VITE_BIN="$FRONTEND_DIR/node_modules/vite/bin/vite.js"
    if [ ! -f "$VITE_BIN" ]; then
      echo "安装前端依赖 ..."
      (cd "$FRONTEND_DIR" && npm install --no-fund --no-audit)
    fi
    if [ ! -f "$VITE_BIN" ]; then
      echo "未找到 vite；请在 frontend 目录执行 npm install" >&2
      exit 1
    fi

    export VITE_PROXY_TARGET="http://127.0.0.1:$BACKEND_PORT"
    echo "启动前端 http://$FRONTEND_HOST:$FRONTEND_PORT ..."
    # Run from frontend/ so Vite uses its own root and vite.config.ts; exec keeps the PID stable.
    if command -v setsid >/dev/null 2>&1; then
      setsid bash -c 'cd "$1" && exec node "$2" --host "$3" --port "$4"' _ \
        "$FRONTEND_DIR" "$VITE_BIN" "$FRONTEND_HOST" "$FRONTEND_PORT" \
        >"$RUN_DIR/frontend.log" 2>&1 &
    else
      nohup bash -c 'cd "$1" && exec node "$2" --host "$3" --port "$4"' _ \
        "$FRONTEND_DIR" "$VITE_BIN" "$FRONTEND_HOST" "$FRONTEND_PORT" \
        >"$RUN_DIR/frontend.log" 2>&1 &
    fi
    FRONTEND_PID=$!
    echo "$FRONTEND_PID" > "$FRONTEND_PID_FILE"

    if command -v curl >/dev/null 2>&1 && \
      ! wait_http "http://$FRONTEND_HOST:$FRONTEND_PORT/" "$FRONTEND_PID" "frontend" 30; then
      stop_pid "$FRONTEND_PID" "前端"
      stop_pid "$BACKEND_PID" "后端"
      rm -f "$FRONTEND_PID_FILE" "$BACKEND_PID_FILE"
      exit 1
    fi
  fi
fi

echo ""
echo "经营管家开发环境已启动"
echo "  前端      http://$FRONTEND_HOST:$FRONTEND_PORT"
echo "  后端      http://127.0.0.1:$BACKEND_PORT"
echo "  数据库    127.0.0.1:$DB_PORT/$DB_NAME"
echo "  日志目录  $RUN_DIR"
echo "  管理员    $BOOTSTRAP_USER"
if [ "$GENERATED_PASSWORD" -eq 1 ] || [ "$DB_CREATED" -eq 1 ]; then
  echo "  初始密码  $BOOTSTRAP_PASSWORD  (已保存到 $PASSWORD_FILE)"
elif [ -f "$PASSWORD_FILE" ]; then
  echo "  初始密码  见 $PASSWORD_FILE（仅库中无用户时生效）"
fi
echo "  停止      ./scripts/stop.sh"
