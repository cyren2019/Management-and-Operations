# 后端（M1）

M1 后端链路：认证与权限、用户/角色与会话管理、项目与进度、合同、往来单位、字典、附件、审计与审批。

- `scope/`：角色 × 模块 → `ScopeContext`；项目/合同/资产范围解析；写路径 `ScopeGuard`。
- `identity/`：登录、CSRF、强制改密、会话注册/吊销（`SessionAdmin`）。
- `system/`：用户、角色、权限目录、密码重置、强制下线。
- `attachment/`：内容寻址的本地附件存储、SHA-256 去重、软删。
- `audit/`：审计字段白名单、敏感字段脱敏。
- `security/`：账号 + IP 双维度登录限速；Redis 实现 + 内存实现。
- `checks/`：12 个数据质量视图的日检服务与定时任务。
- `relation/`：合同-合同关联图谱查询；节点/边按数据范围过滤，边权按外委分配金额或比例折算。
- `web/ApiExceptionHandler`：越权 404、登录限流 429、附件超限 413。

数据库迁移仍是 `../db/migration` 的 V1–V10，Maven 构建时复制到 classpath，Spring Boot 启动时由 Flyway 执行。

## Docker

后端镜像由 `backend/Dockerfile` 多阶段构建，构建上下文是仓库根目录（Flyway 迁移需要 `db/migration`）：

```bash
docker compose up -d --build backend
```

运行时使用非 root 用户 `ops`，附件挂载到 `/data/attachments`，健康检查读取 `/actuator/health`。

## 跑测试

集成测试使用真实 PostgreSQL（不用 Testcontainers：本机 Docker Desktop 29 的 Java 客户端握手返回 400），脚本会起一个临时容器：

```powershell
cd backend
.\run-tests.ps1
```

或分步：

```powershell
.\test-db.ps1          # postgres:16-alpine, localhost:55432/ops_test
.\mvnw.cmd test
.\test-db-down.ps1
```

## 已实现 API

| 模块 | 端点 |
|---|---|
| 认证 | `GET /api/auth/csrf`、`POST /api/auth/login`、`GET /api/auth/me`、`POST /api/auth/logout`、`POST /api/auth/change-password` |
| 用户/角色 | `GET/POST /api/users`、`GET/PUT /api/users/{id}`、`POST /api/users/{id}/reset-password`、`POST /api/users/{id}/force-logout`、`GET /api/users/{id}/sessions`、`GET /api/users/lookup`、`GET /api/roles`、`PUT /api/roles/{id}/permissions`、`GET /api/permissions` |
| 项目 | `GET/POST /api/projects`、`GET/PUT /api/projects/{id}`、`POST /api/projects/{id}/status`、成员、项目关系、关联合同、`GET/POST /api/projects/{id}/progress` |
| 合同 | `GET/POST /api/contracts`、`GET/PUT /api/contracts/{id}`、状态、项目关联、合同关联（外委→承揽）、变更创建/提交/审核/驳回 |
| 履约节点 | `GET/POST /api/contracts/{id}/milestones`、`PUT/DELETE /api/contracts/{id}/milestones/{milestoneId}`、`POST /api/contracts/{id}/milestones/generate`；已完成节点不可改计划、不可删除 |
| 收付款 | `GET/POST /api/cash-records`、`GET /api/cash-records/summary`、`PUT /api/cash-records/{id}`、`POST /api/cash-records/{id}/void`、`POST /api/cash-records/{id}/reverse`；方向由合同类型带出，红冲生成负数记录；外委累计付款超有效金额阻断 |
| 执行分析 | `GET /api/analytics/dashboard/income-expense`、`GET /api/analytics/dashboard/sales-execution`、`GET /api/analytics/dashboard/milestones`、`GET /api/analytics/contracts/{id}/execution` |
| 往来单位 | `GET/POST /api/counterparties`、`GET/PUT /api/counterparties/{id}`、启用/停用；编码由服务端自动生成（`WL` + 年份 + 4 位），创建后不可修改 |
| 关联图谱 | `GET /api/relations/graph`；合同-合同图（外委→承揽），节点上限 200、边上限 500，支持状态/负责人/聚焦筛选 |
| 编号规则 | `GET /api/number-rules`（只读） |
| 附件 | `POST /api/attachments`（multipart）、`GET /api/attachments`、`GET /api/attachments/{id}/download`、`DELETE /api/attachments/{id}`；支持 `PROJECT`/`CONTRACT`/`CONTRACT_CHANGE` |
| 字典 | `GET /api/dictionaries?types=...` |

登录使用 HttpOnly Session + CSRF（`X-XSRF-TOKEN`），最多 3 个并发会话，超出时淘汰最旧会话；权限变更、重置密码、停用与强制下线都会吊销目标用户的会话，下一次请求返回 `401 SESSION_EXPIRED`。所有写接口校验权限点与数据范围，越权 404。首个管理员通过 `OPS_BOOTSTRAP_ADMIN_ENABLED=true` + `OPS_BOOTSTRAP_ADMIN_PASSWORD` 初始化，首次登录强制改密。

附件根目录由 `OPS_ATTACHMENT_ROOT` 配置（Docker 下为命名卷 `/data/attachments`，本机运行默认 `./data/attachments`），单文件上限 20 MB；物理文件按 SHA-256 内容寻址，删除只做软删，暂不回收孤儿文件。

测试覆盖：

- 六角色 × 八模块的 scope 映射；项目经理/商务/财务/研发的实际范围；越权读写 404。
- 登录/CSRF/会话、5 次账号失败 / 20 次 IP 失败锁定、强制改密拦截、会话列表与强制下线。
- 用户创建/停用/角色分配、自锁保护、临时密码重置与首次改密、角色权限覆盖与 `OPS_ADMIN` 不可变。
- 项目创建/更新/状态/成员/关系/期间进度；合同创建、项目关联、合同关联（外委→承揽）、变更提交与审核、自审拒绝。
- 附件上传/列表/下载/去重/软删，项目与合同两类数据范围，不支持的业务类型与超限。
- 往来单位自动编码（格式、序列、更新不可改码）、读写权限与字典读取；审计与审批记录落库。
- 合同关联图谱：节点/边数量、外委分配金额/比例折算边权、状态/负责人/聚焦筛选、数据范围过滤与图谱权限。
- 外委关联创建校验：至少一份承揽合同、分配合计上限、重复关联、承揽侧只读与可见合计。
- `ops_app` 角色不能改审计、不能删财务台账、不能 TRUNCATE。
- 审计投影不落密码哈希，手机号/邮箱/税号脱敏。
- 归档项目与终止合同的写入守卫；红冲负数与合同收付款例外。
- 日检服务跑通 14 个视图，覆盖项目-合同关联缺失、外委未关联、合同关联分配合计等。
- 履约节点：新增/编辑/删除、按月生成与尾差、完成节点不可改计划/不可删除、类型与合同类型匹配、外委无项目可生效。
- 收付款：方向与往来单位带出、多项目必须选项目、编辑/作废/红冲、红冲单次与作废互斥、权限；外委累计付款上限（含期初、红冲净额、作废排除）、合同变更减额下限、数据库触发器并发兜底。
- 执行分析：外委分配折算、月度计划/实际、下月计划回款、期初排除、不可见外委不计入、数据范围与权限。

最近一次：56 tests, 0 failures / 0 errors。
