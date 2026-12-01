# 启动 / 停止脚本

一套脚本同时覆盖 Windows 与 Linux，默认拉起 **PostgreSQL 容器 + 后端 jar + Vite 前端**。

| 平台 | 启动 | 停止 |
|---|---|---|
| Windows（PowerShell） | `.\scripts\start.ps1` | `.\scripts\stop.ps1` |
| Linux / macOS / WSL | `./scripts/start.sh` | `./scripts/stop.sh` |

Windows 的 Git Bash 不能可靠地管理原生进程，`.sh` 脚本检测到 MSYS/MinGW 会提示改用 PowerShell 脚本。

## 前置

- JDK 21（`java` 在 PATH）
- Node.js 20+（`node` / `npm` 在 PATH）
- Docker（本机开发数据库；不用 Docker 可加 `--no-db` / `-NoDb` 连接现有数据库）

Linux 首次使用：

```bash
chmod +x scripts/start.sh scripts/stop.sh
```

## 启动

```powershell
# Windows
.\scripts\start.ps1
.\scripts\start.ps1 -SkipBuild          # 跳过打包
.\scripts\start.ps1 -ForceBuild         # 强制打包
.\scripts\start.ps1 -NoFrontend         # 只起数据库 + 后端
.\scripts\start.ps1 -NoDb               # 连接现有数据库
```

```bash
# Linux
./scripts/start.sh
./scripts/start.sh --skip-build
./scripts/start.sh --force-build
./scripts/start.sh --no-frontend
./scripts/start.sh --no-db
```

脚本会：

1. 启动或创建 `ops-db` 容器，等待 `pg_isready`；
2. 按需执行 `mvnw package`（jar 不存在或源码/迁移比 jar 新时）；
3. 后台启动后端，等待 `/actuator/health`；
4. 按需 `npm install`，后台启动 Vite，等待首页 200；
5. 打印访问地址、日志目录和管理员信息。

重复执行是安全的：已在运行的组件会跳过；端口被其他进程占用会直接报错并提示改端口。

## 停止

```powershell
.\scripts\stop.ps1                # 停前端、后端、数据库容器（数据保留）
.\scripts\stop.ps1 -KeepDb        # 保留数据库容器
.\scripts\stop.ps1 -RemoveDb      # 删除数据库容器（清空数据）和管理员密码文件
```

```bash
./scripts/stop.sh
./scripts/stop.sh --keep-db
./scripts/stop.sh --remove-db
```

## 配置

默认值见 [dev.env.example](dev.env.example)。需要修改时复制为 `scripts/dev.env`：

```bash
cp scripts/dev.env.example scripts/dev.env
```

`dev.env` 已被 git 忽略；**已存在的系统环境变量优先于该文件**，文件中的空值不会覆盖默认值。

常用项：

| 变量 | 默认 | 说明 |
|---|---|---|
| `OPS_DB_CONTAINER` | `ops-db` | Docker 容器名 |
| `OPS_DB_PORT` | `55433` | 映射到宿主机的端口（避开测试库 55432） |
| `OPS_DB_NAME` | `ops` | 数据库名 |
| `OPS_BACKEND_PORT` | `8081` | 后端端口（8080 常被其他项目占用） |
| `OPS_FRONTEND_PORT` | `5173` | 前端端口 |
| `OPS_FRONTEND_HOST` | `127.0.0.1` | Vite 监听地址，需要局域网访问时改为 `0.0.0.0` |
| `OPS_RATE_LIMIT_STORE` | `memory` | 开发环境不依赖 Redis；生产改为 `redis` |
| `OPS_ATTACHMENT_ROOT` | `backend/data/attachments` | 附件持久化目录 |
| `OPS_BOOTSTRAP_ADMIN_PASSWORD` | 空 | 留空则首次启动自动生成 |

## 首次登录

仅当 `app_user` 表为空时创建管理员（默认 `admin`）。密码来源：

- 设置了 `OPS_BOOTSTRAP_ADMIN_PASSWORD`：使用该值；
- 未设置：首次启动生成 16 位密码，保存到 `.run/admin-password.txt` 并打印一次。

首次登录会强制修改密码。库里已有用户后，启动脚本不会再创建管理员。

## 日志与进程

```text
.run/
├── backend.pid / frontend.pid
├── backend.log / backend.err.log
├── frontend.log / frontend.err.log
└── admin-password.txt      # 自动生成时才有
```

`.run/` 已被 git 忽略。后端输出同时包含 Flyway 迁移与启动日志；启动失败时脚本会打印日志末尾 30 行。

## 数据保留

- 默认 `stop` 只 `docker stop`，数据在 `ops-db` 容器内，下次 `start` 自动恢复；
- `--remove-db` / `-RemoveDb` 会 `docker rm -f`，下次启动是全新库，需要重新登录初始化管理员；
- 后端附件在 `backend/data/attachments`（或 `OPS_ATTACHMENT_ROOT`），删库不会自动清理，需要时手动删除。
