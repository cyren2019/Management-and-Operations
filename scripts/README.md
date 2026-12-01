# 启动 / 停止脚本

一套脚本同时覆盖 Windows 与 Linux，默认用 **Docker Compose** 拉起 PostgreSQL、Redis、后端和 Vite 前端。

| 平台 | 启动 | 停止 |
|---|---|---|
| Windows（PowerShell） | `.\scripts\start.ps1` | `.\scripts\stop.ps1` |
| Linux / macOS / WSL | `./scripts/start.sh` | `./scripts/stop.sh` |

Windows 的 Git Bash 请改用 PowerShell 脚本；`.sh` 脚本在 MSYS/MinGW 下会直接提示。

## 前置

- Docker Desktop / Docker Engine，含 Compose v2
- 不再需要宿主机安装 JDK 或 Node.js

## 启动

```powershell
# Windows
.\scripts\start.ps1
.\scripts\start.ps1 -SkipBuild          # 不重建镜像
.\scripts\start.ps1 -ForceBuild         # 忽略缓存重建镜像
.\scripts\start.ps1 -NoFrontend         # 只起数据库、Redis、后端
.\scripts\start.ps1 -NoDb               # 连接现有数据库
```

```bash
# Linux / macOS / WSL
./scripts/start.sh
./scripts/start.sh --skip-build
./scripts/start.sh --force-build
./scripts/start.sh --no-frontend
./scripts/start.sh --no-db
```

脚本会：

1. 检查 Docker、Docker 引擎和 Compose；
2. 首次启动时把旧版 `ops-db` 容器的数据迁移到命名卷 `ops_pgdata`（保留管理员密码与业务数据）；
3. 生成或读取 `.run/admin-password.txt`；
4. 执行 `docker compose up -d --build --wait`，等待所有健康检查通过；
5. 打印访问地址、管理员信息和日志入口。

任何一步失败都会把错误、`docker compose ps` 与各服务日志末尾写入 `.run/start-failure.log`；从快捷方式/双击运行时窗口会等待回车再关闭。重复执行是安全的：已在运行的容器会复用。

直接使用 Compose 也可以：

```bash
docker compose up -d --build
```

## 服务与端口

| 服务 | 容器名 | 地址 | 说明 |
|---|---|---|---|
| 前端 | `ops-frontend` | http://127.0.0.1:8089 | Vite dev server，源码 bind mount，支持热更新 |
| 后端 | `ops-backend` | http://127.0.0.1:10080 | Spring Boot + Flyway |
| PostgreSQL | `ops-db` | 127.0.0.1:55433 | 数据卷 `ops_pgdata` |
| Redis | `ops-redis` | Compose 内部 `redis:6379` | 不映射宿主机端口，避免与 pms 的 6379 冲突 |

前端容器的 `/api` 代理到 `http://backend:10080`；Session Cookie 与 CSRF 仍是同源访问。

## 停止

```powershell
.\scripts\stop.ps1                 # 停止并删除容器，数据卷保留
.\scripts\stop.ps1 -KeepDb         # 只停前端/后端/Redis，保留数据库运行
.\scripts\stop.ps1 -RemoveDb       # 删除数据库数据卷与管理员密码文件
```

```bash
./scripts/stop.sh
./scripts/stop.sh --keep-db
./scripts/stop.sh --remove-db
```

`-RemoveDb` / `--remove-db` 只删除 `ops_pgdata` 和 `.run/admin-password.txt`；附件卷 `ops_attachments` 与 Redis 卷 `ops_redisdata` 保留。需要全部清空时：

```bash
docker compose down -v
```

## 配置

默认值见 [dev.env.example](dev.env.example)。需要修改时复制为 `scripts/dev.env`：

```bash
cp scripts/dev.env.example scripts/dev.env
```

`dev.env` 已被 git 忽略；**已存在的系统环境变量优先于该文件**，文件中的空值不会覆盖默认值。

| 变量 | 默认 | 说明 |
|---|---|---|
| `OPS_DB_CONTAINER` | `ops-db` | PostgreSQL 容器名 |
| `OPS_DB_PORT` | `55433` | 映射到宿主机的端口 |
| `OPS_DB_NAME` / `OPS_DB_USER` / `OPS_DB_PASSWORD` | `ops` / `postgres` / `postgres` | 数据库连接 |
| `OPS_DB_URL` | 空 | `-NoDb` 时的外部 JDBC URL；留空则连接 `host.docker.internal` |
| `OPS_BACKEND_PORT` | `10080` | 后端端口 |
| `OPS_FRONTEND_PORT` | `8089` | 前端端口 |
| `OPS_RATE_LIMIT_STORE` | `redis` | 开发默认走 Compose 内的 Redis |
| `OPS_CHECKS_ENABLED` | `false` | 日检定时任务 |
| `OPS_BOOTSTRAP_ADMIN_PASSWORD` | 空 | 留空则首次启动自动生成 |

## 首次登录

仅当 `app_user` 表为空时创建管理员（默认 `admin`）。密码来源：

- 设置了 `OPS_BOOTSTRAP_ADMIN_PASSWORD`：使用该值；
- 未设置：首次启动生成 16 位密码，保存到 `.run/admin-password.txt` 并打印一次。

首次登录会强制修改密码。库里已有用户后，启动脚本不会再创建管理员。

## 日志与数据

```text
.run/
├── admin-password.txt      # 自动生成时才有
└── start-failure.log       # 仅本次启动失败时生成
```

查看容器日志：

```bash
docker compose logs -f backend
docker compose logs -f frontend
docker compose ps
```

数据卷：

| 卷 | 用途 | 备份示例 |
|---|---|---|
| `ops_pgdata` | PostgreSQL 数据 | `docker run --rm -v ops_pgdata:/data -v ${PWD}:/backup alpine tar czf /backup/ops-db.tgz -C /data .` |
| `ops_attachments` | 附件 | 同上，把卷名换成 `ops_attachments` |
| `ops_redisdata` | Redis AOF | 一般不需要备份 |

旧版脚本创建的 `ops-db` 容器在首次新启动时会被迁移到 `ops_pgdata` 并移除；原匿名卷保留作为备份，可用 `docker volume ls -f dangling=true` 找到。

## 前端热更新

`frontend/src`、`index.html`、`vite.config.ts`、`tsconfig.json` 以 bind mount 挂进容器，修改后 Vite 会热更新。Docker Desktop 的部分文件系统不发送 inotify 事件，Compose 已设置 `VITE_USE_POLLING=true` 使用轮询。

修改 `package.json` / `package-lock.json` 后需要重建前端镜像：

```powershell
.\scripts\start.ps1 -ForceBuild
```
