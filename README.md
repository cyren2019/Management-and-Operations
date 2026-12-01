# 部门经营管理平台

以项目为业务载体、合同为交易主线、预算与经营流水为数据基础、经营分析为核心目标的部门经营管理平台。一期为 Web 端内网系统，不替代财务核算系统。

- 需求基线：[软件规格需求说明书.md](软件规格需求说明书.md)
- 术语表：[GLOSSARY.md](GLOSSARY.md)
- 架构决策：[docs/adr/README.md](docs/adr/README.md)

## 本地启动

Windows（PowerShell）：

```powershell
.\scripts\start.ps1
```

Linux / macOS / WSL：

```bash
chmod +x scripts/*.sh
./scripts/start.sh
```

脚本会拉起 PostgreSQL 容器（55433）、后端（10080）和前端（8089），首次启动自动生成管理员密码并保存到 `.run/admin-password.txt`。停止、端口/数据库配置与日志说明见 [scripts/README.md](scripts/README.md)。

```powershell
.\scripts\stop.ps1            # 停服务，保留数据库数据
.\scripts\stop.ps1 -RemoveDb  # 连数据库容器一起删除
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
- [db/migration/](db/migration/README.md)：Flyway V1–V7 可执行迁移
- [db/tests/smoke.sql](db/tests/smoke.sql)：视图、状态机、asOf、红冲、禁删与资本化守卫的冒烟脚本
- [backend/](backend/README.md)：M1 后端（scope、认证/会话、用户与角色、项目与进度、合同、附件、审计脱敏、登录限速、日检、V6/V7 写入守卫）
- [frontend/](frontend/README.md)：Vue 3 + Vite 前端（登录/改密、驾驶舱台账概览、项目与进度、合同与变更、项目-合同关联图谱、往来单位、附件、用户与角色、字典与编号规则）

> 当前状态：设计基线 v1.3（2026-12-01）。设计层 P1 已清零；V1–V8 与冒烟脚本已在 `postgres:16-alpine` 上执行通过。M1 后端链路已完成：登录/CSRF/会话、用户与角色、scope 读写守卫、项目与进度、合同（关联/变更审批）、往来单位（自动编码）、关联图谱、附件、字典与编号规则、审计与审批记录；41 个后端测试全部通过。Vue 3 前端已落地，生产构建通过，并在临时 PostgreSQL + 后端 jar 上完成登录/强制改密、项目创建与进度、合同创建/关联/生效/变更提交、客户与附件的端到端验证。剩余：期间指标 Mapper、导入主数据撤销路径，以及成本/资金/研发/资产/经营分析页面。详见 [评审报告](docs/design/07-review-report.md)、[backend/README.md](backend/README.md) 与 [frontend/README.md](frontend/README.md)。
