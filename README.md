# 部门经营管理平台

以项目为业务载体、合同为交易主线、预算与经营流水为数据基础、经营分析为核心目标的部门经营管理平台。一期为 Web 端内网系统，不替代财务核算系统。

- 需求基线：[软件规格需求说明书.md](软件规格需求说明书.md)
- 术语表：[GLOSSARY.md](GLOSSARY.md)
- 架构决策：[docs/adr/README.md](docs/adr/README.md)

## 本地启动

前置只有 Docker Desktop / Docker Engine（含 Compose v2），不再需要本机 JDK 或 Node.js。

Windows（PowerShell）：

```powershell
.\scripts\start.ps1
```

Linux / macOS / WSL：

```bash
chmod +x scripts/*.sh
./scripts/start.sh
```

脚本用 Docker Compose 拉起 PostgreSQL（55433）、Redis（容器内）、后端（10080）和 Vite 前端（8089），首次启动自动生成管理员密码并保存到 `.run/admin-password.txt`。也可以直接执行 `docker compose up -d --build`。停止、端口/数据库配置、日志与热更新说明见 [scripts/README.md](scripts/README.md)。

```powershell
.\scripts\stop.ps1            # 停服务，保留数据库数据
.\scripts\stop.ps1 -RemoveDb  # 删除数据库数据卷
```

## 设计文档

| 文档 | 内容 |
|---|---|
| [01-architecture.md](docs/design/01-architecture.md) | 总体架构、模块划分、权限/指标/审计/导入机制、部署 |
| [02-domain-model.md](docs/design/02-domain-model.md) | 领域模型、状态机、业务规则落地、关键场景 |
| [03-metric-dictionary.md](docs/design/03-metric-dictionary.md) | 全部经营指标的口径、来源与下钻 |
| [04-api.md](docs/design/04-api.md) | REST 接口概要、权限、错误码、导入协议 |
| [05-ui-pages.md](docs/design/05-ui-pages.md) | 导航、页面清单、图谱与交互规范 |
| [06-roadmap.md](docs/design/06-roadmap.md) | 四个里程碑、验收映射、测试与上线计划 |
| [07-review-report.md](docs/design/07-review-report.md) | 多智能体设计评审：10 组 P1、13 组 P2、6 个待拍板问题 |

## 数据库

- [db/schema.sql](db/schema.sql)：PostgreSQL 16 结构基线（设计参考）
- [db/seed.sql](db/seed.sql)：部门、角色、权限目录、字典、编号规则
- [db/migration/](db/migration/README.md)：Flyway V1–V12 可执行迁移
- [db/tests/smoke.sql](db/tests/smoke.sql)：视图、状态机、asOf、红冲、禁删与资本化守卫的冒烟脚本
- [backend/](backend/README.md)：后端（scope、认证/会话、用户与角色、项目与进度、合同与合同关联、履约节点、收付款、执行分析、附件、审计脱敏、登录限速、日检、V6–V12 写入守卫/外委关联/付款上限）
- [frontend/](frontend/README.md)：Vue 3 + Vite + ECharts 前端（登录/改密、驾驶舱收入支出、项目与进度、合同与变更、合同执行/履约节点/收付款、合同关联图谱（外委→承揽）、往来单位、附件、用户与角色、字典与编号规则）

> 当前状态：设计基线 v1.5（2026-12-02）。设计层 P1 已清零；V1–V12 与冒烟脚本已在 `postgres:16-alpine` 上执行通过。后端已完成：登录/CSRF/会话、用户与角色、scope 读写守卫、项目与进度、合同（项目关联/外委来源关联/变更审批）、履约节点、收付款（作废/红冲、外委付款上限）、承揽合同执行视图、驾驶舱月度收入支出、往来单位（自动编码）、合同关联图谱、附件、字典与编号规则、审计与审批记录；56 个后端测试全部通过。Vue 3 + ECharts 前端已落地，驾驶舱收入支出、合同执行/履约节点/收付款页签与生产构建通过；本地运行使用 Docker Compose（PostgreSQL + Redis + 后端 + Vite 前端）。剩余：结算记录、收入确认与成本页面、导入主数据撤销路径，以及研发/资产/经营分析完整页面。详见 [评审报告](docs/design/07-review-report.md)、[backend/README.md](backend/README.md) 与 [frontend/README.md](frontend/README.md)。
