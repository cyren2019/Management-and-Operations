# 后端骨架（门禁实现）

这是 M1 开工前的最小 Spring Boot 后端，用来先把三项门禁落成可测试的代码：

- `scope/`：角色 × 模块 → `ScopeContext`；项目/合同/资产范围解析；写路径 `ScopeGuard`。
- `audit/`：审计字段白名单、敏感字段脱敏。
- `security/`：账号 + IP 双维度登录限速；Redis 实现 + 内存实现。
- `checks/`：12 个数据质量视图的日检服务与定时任务。
- `web/ApiExceptionHandler`：越权 404、登录限流 429。

数据库迁移仍是 `../db/migration` 的 V1–V7，Maven 构建时复制到 classpath，Spring Boot 启动时由 Flyway 执行。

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
| 项目 | `GET/POST /api/projects`、`GET/PUT /api/projects/{id}`、`POST /api/projects/{id}/status`、成员与项目关系 |
| 合同 | `GET/POST /api/contracts`、`GET/PUT /api/contracts/{id}`、状态、项目关联、变更创建/提交/审核/驳回 |
| 往来单位 | `GET/POST /api/counterparties`、`GET/PUT /api/counterparties/{id}`、启用/停用 |
| 字典 | `GET /api/dictionaries?types=...` |

登录使用 HttpOnly Session + CSRF（`X-XSRF-TOKEN`）；所有写接口校验权限点与数据范围，越权 404。首个管理员通过 `OPS_BOOTSTRAP_ADMIN_ENABLED=true` + `OPS_BOOTSTRAP_ADMIN_PASSWORD` 初始化，首次登录强制改密。

测试覆盖：

- 六角色 × 八模块的 scope 映射；项目经理/商务/财务/研发的实际范围；越权写 404 异常。
- 登录/CSRF/会话、5 次账号失败 / 20 次 IP 失败锁定、强制改密拦截。
- 项目创建/更新/状态/成员/关系；合同创建、项目关联、变更提交与审核、自审拒绝。
- 往来单位与字典读写权限；审计与审批记录落库。
- `ops_app` 角色不能改审计、不能删财务台账、不能 TRUNCATE。
- 审计投影不落密码哈希，手机号/邮箱/税号脱敏。
- 归档项目与终止合同的写入守卫；红冲负数与合同收付款例外。
- 日检服务跑通 12 个视图并发现项目-合同关联缺失。

最近一次：30 tests, 0 failures / 0 errors。
