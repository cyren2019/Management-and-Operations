# 总体架构设计（v1.1）

> v1.1 依据 [多智能体评审报告](07-review-report.md) 修订：数据范围贯穿所有读取出口、指标缓存按范围隔离、会话吊销、审计脱敏、导入期初审核、结算/审批/研发资本模型补齐。
> 领域模型见 [02](02-domain-model.md)，指标见 [03](03-metric-dictionary.md)，接口见 [04](04-api.md)，页面见 [05](05-ui-pages.md)，计划见 [06](06-roadmap.md)。

## 1. 目标与约束

| 项 | 结论 | 来源 |
|---|---|---|
| 用户规模 | 约 50 人，单部门 | PRD 11.1 |
| 数据规模 | ≥ 10 万条经营流水，日查询与统计 | PRD 11.1 |
| 响应目标 | 列表/详情 < 2s，图表 < 3s | PRD 11.1 |
| 部署 | 内网，单机 Docker Compose，Nginx TLS | 本轮确认 |
| 交付 | 一次性上线，内部四个纵向里程碑 | 本轮确认 |
| 边界 | 不替代财务核算；与 PMS 以项目编号对齐 | ADR-0001 |
| 金额口径 | 一期不做税额换算 | ADR-0002 |
| 指标 | 单一指标口径层；指标必须带数据范围 | ADR-0006、ADR-0017 |
| 权限 | 角色管模块，关系管数据；范围贯穿所有读取出口 | ADR-0007、ADR-0017 |

架构选择：**模块化单体**。50 人、单部门、数据量可控，微服务、事件总线、独立报表引擎只会提高运维与一致性成本。模块边界按业务能力划分，未来需要拆分时可按包切出服务。

## 2. 总体架构

```mermaid
flowchart LR
    B[浏览器<br/>Chrome / Edge] --> N[Nginx<br/>TLS / 静态资源 / /api 反代]
    N --> A[Spring Boot 应用<br/>模块化单体]
    A --> P[(PostgreSQL 16)]
    A --> R[(Redis 7<br/>Session / 权限 / 指标缓存)]
    A --> F[[本地附件卷<br/>/data/attachments]]
    A -. 项目编号深链 .-> M[现有 PMS<br/>任务 / 里程碑 / 甘特图]
    A --> X[Excel 导入 / 导出]
```

- **认证**：HttpOnly Session Cookie + CSRF，沿用 PMS 已验证模式；增加 `auth_version` 会话吊销。
- **业务数据**：全部存 PostgreSQL；Redis 只存会话、权限快照和短时指标缓存。
- **附件**：本地文件系统卷，`StorageService` 抽象；未来可切 S3/MinIO。
- **PMS**：不共享数据库、不互相调用；一期只约定项目编号与深链。

## 3. 技术栈

| 层 | 选型 | 说明 |
|---|---|---|
| 后端语言 | Java 21 | 与 PMS 一致 |
| 后端框架 | Spring Boot 3.3、Spring Security、Spring Validation | Session + CSRF、参数校验 |
| 持久层 | MyBatis-Plus 3.5、Flyway | 手写 SQL 为主；DDL 由 Flyway 管理 |
| 数据库 | PostgreSQL 16 | 视图、部分索引、窗口函数足够支撑指标层 |
| 缓存 | Redis 7 | Session、权限快照、指标缓存 |
| 前端 | Vue 3 + TypeScript、Vite、Pinia、Vue Router | SPA |
| UI | Element Plus | 与 PMS 一致 |
| 图表 | ECharts 5 | 趋势、结构、排行 |
| 关系图 | AntV G6 5 | 合同关系图谱 |
| 导入导出 | Apache POI / EasyExcel | 模板版本化、流式读写 |
| 部署 | Docker Compose、Nginx | 单机内网 |
| 测试 | JUnit 5、Testcontainers(PostgreSQL)、Vitest、Playwright | 单元 / 集成 / 端到端 |

## 4. 后端模块划分

```
com.company.ops
├── common/              # 结果包装、异常、分页、审计切面、编号、存储、Excel
├── scope/               # 数据范围解析：角色 × 模块 → ScopeContext / 范围指纹
├── identity/            # 登录、用户、角色、权限点、会话吊销
├── approval/            # 单级审核、审批记录、驳回
├── counterparty/        # 往来单位
├── project/             # 项目、成员、关系、进度、预计成本、研发/资本档案
├── contract/            # 合同、变更、关联、履约节点、结算、图谱查询
├── budget/              # 预算版本与明细
├── cost/                # 成本、资本化标记、跨项目分摊
├── fund/                # 收入确认、资金流水、应收应付
├── labor/               # 工时与费率（辅助测算）
├── rd/                  # 研发成果与应用
├── asset/               # 资产、使用、折旧与分摊
├── metric/              # 指标注册表与指标服务（唯一口径）
├── report/              # 驾驶舱、经营分析、导出编排
├── graph/               # 合同关系图谱查询
├── importjob/           # Excel 批次导入、期初审核、撤销
├── attachment/          # 附件
├── ops/                 # 月度经营归集、数据异常中心
└── system/              # 字典、编号规则、年度目标、审计查询
```

模块内统一分层：`controller / service / domain / mapper / dto`。

**依赖方向矩阵**（ArchUnit 守护，取代口述规则）：

| 模块 | 允许依赖 |
|---|---|
| `common` | 无业务模块 |
| `scope` | `common` + 只读 Mapper（project/contract/member/relation/rd application） |
| `metric` | `common`、`scope`、各模块只读查询端口 |
| `report` | `metric`、`scope`、只读查询端口 |
| `graph` | `scope`、`project`/`contract`/`counterparty`/`rd` 的只读端口 |
| `attachment` | `scope`、`common` |
| `importjob` | 各模块写服务、`scope`、`approval` |
| 业务模块 | `common`、`scope`、`approval`；不得依赖 `metric`/`report` |

`scope` 是唯一可以查询“用户能看到哪些项目/合同”的模块；其他模块只消费 `ScopeContext`，不得各自复制权限 SQL。

## 5. 前端结构

```
src/
├── api/                 # 按模块拆分的请求封装（统一错误、CSRF）
├── stores/              # 会话、用户偏好、字典缓存
├── router/              # 路由与菜单权限守卫
├── layouts/             # 主框架、面包屑、页签
├── components/          # MoneyText、StatusTag、AttachmentPanel、AuditPanel、
│                        # ApprovalBar、ApprovalHistory、DrilldownDrawer、
│                        # ImportWizard、GraphCanvas、ProgressBar
├── views/               # dashboard / ops / project / contract / cost / fund /
│                        # rd / asset / report / system
└── utils/               # 金额格式化、日期、导出下载
```

约定：金额统一 `MoneyText`；状态统一 `StatusTag`；列表统一 `PageTable`；下钻统一 `DrilldownDrawer`；审批统一 `ApprovalBar + ApprovalHistory`。

## 6. 关键机制

### 6.1 认证、会话与数据范围

- 登录：用户名 + 密码（BCrypt），首次登录强制改密；失败 5 次锁定 15 分钟；密码长度 ≥ 10，包含大小写/数字/符号；最近 5 次历史哈希存 `password_history`，禁止重用。
- 限速：账号 + IP 双维度；同一 IP 跨账号失败累计同样触发退避，避免密码喷洒与锁定 DoS。
- 会话：HttpOnly + Secure + SameSite=Lax；登录成功后轮换 Session ID；30 分钟无操作失效；单用户最多 3 个并发会话。
- 吊销：`app_user.auth_version`。停用、改密、重置密码、角色变更、**角色权限点变更**时递增受影响用户的 `auth_version`，删除其全部 Redis Session，并失效权限缓存。权限缓存键包含 `auth_version`。
- 强制改密：全局 Filter 检查 `must_change_password`，只放行 `/auth/change-password`、`/auth/logout`、`/auth/me`、`/auth/csrf`。
- 登录失败、登出、停用、改密全部落审计。

**数据范围**（ADR-0007、ADR-0017）：角色只决定模块/动作；数据范围按 `(user, module)` 解析，返回 `ScopeContext`。

| 范围码 | 解析 |
|---|---|
| `ALL` | 无过滤 |
| `MEMBER_PROJECTS` | `project.manager_id = :uid` ∪ `project_member.user_id = :uid` |
| `RELATED_PROJECTS` | `MEMBER_PROJECTS` ∪ 经 `project_relation` 直达的项目 ∪ 应用了本人研发成果的项目 ∪ 本人负责合同关联的项目 |
| `PROJECT_CONTRACTS` | 经 `project_contract_relation` 关联到范围内项目的合同 |
| `OWNER_CONTRACTS` | `contract.owner_id = :uid` |
| `OWNER_OR_PROJECT_CONTRACTS` | 上述两者并集 |
| `RD_COSTS` | 范围内研发项目（`project_type='RD'`）的成本 |
| `USED_ASSETS` | `asset_usage.project_id` 在范围内项目的资产 |
| `SOURCED_ASSETS` | `asset.source_contract_id` 在本人负责合同内的资产 |
| `NONE` | 空集 |

模块默认范围（按 PRD 3.2，实施时可调）：

| 模块 | 部门负责人 | 经营管理员 | 项目经理 | 商务 | 财务 | 研发 |
|---|---|---|---|---|---|---|
| 驾驶舱 | ALL | ALL | RELATED_PROJECTS | RELATED_PROJECTS | ALL | RELATED_PROJECTS |
| 项目 | ALL | ALL | MEMBER_PROJECTS | ALL（只读） | ALL（只读） | RELATED_PROJECTS |
| 合同 | ALL | ALL | OWNER_OR_PROJECT_CONTRACTS | ALL | ALL（只读） | PROJECT_CONTRACTS |
| 成本 | ALL | ALL | MEMBER_PROJECTS | ALL（只读） | ALL | RD_COSTS |
| 资金 | ALL | ALL | MEMBER_PROJECTS（只读） | OWNER_OR_PROJECT_CONTRACTS | ALL | NONE |
| 研发 | ALL | ALL | RELATED_PROJECTS（研发） | NONE | ALL（只读） | ALL |
| 资产 | ALL | ALL | USED_ASSETS | SOURCED_ASSETS | ALL（只读） | USED_ASSETS |
| 经营分析 | ALL | ALL | NONE | NONE | ALL | NONE |
| 系统配置 | 授权 | 授权 | NONE | NONE | NONE | NONE |

- “授权范围”一期由关系推导，不实现逐条授权（ADR-0007）；系统配置的“授权”等价于角色权限点授予。
- 所有读取出口统一走 `DataScopeGuard`：列表、详情、下钻、导出、图谱节点与边、附件下载、审批记录、审计查询。越权对象一律返回 404，避免泄露存在性。
- **写路径同样必须校验目标对象范围**：`assertWritable(scope, projectId/contractId)` 用于项目成员、项目关系、研发成果应用、成本分摊行、附件上传/删除、结算/变更/收付款的关联对象。关系即授权，任何“把自己加入项目/把成果应用到项目/把项目与项目关联”的动作都不得突破调用者现有范围；跨范围变更仅管理员可执行并审计。
- 详情接口拿到对象后必须做二次校验；图谱遍历逐节点过滤；导出同时要求 view + export 权限；审批查询按 `doc_type` 反查合同/预算/收入对象并应用同一范围。
- 附件上传、列表、删除统一走 `biz_type → (module, resolver, permission, scope)` 注册表；未注册类型 404。

### 6.2 指标口径层

`metric` 模块维护指标注册表：每个指标一个 `MetricDefinition`（编码、名称、口径、来源、下钻、可作用范围码、是否余额指标）。计算函数只能调用只读 Mapper 或视图，禁止在 controller/report 拼 SQL。

`MetricService` 签名显式接收 `ScopeContext`：

```java
MetricResult query(String code, MetricParams params, ScopeContext scope, Instant asOf)
```

- 每个 `MetricDefinition` 必须声明**来源模块**（project/contract/cost/fund/rd/asset）；`scope` 模块按该模块解析 `ScopeContext`，不能统一用驾驶舱范围。驾驶舱聚合由各指标按其来源模块范围计算，部门总额只对 `ALL` 开放；下钻复用同一解析结果，保证合计一致。
- 聚合 SQL 必须把 `ScopeContext` 下推为项目/合同谓词；`ALL` 才返回部门总额。
- 缓存键：`metric:{code}:{paramsHash}:{module}:{scopeFingerprint}:{domainVersion}`。`scopeFingerprint = SHA-256(module + scopeCode + sortedIds)`，禁止裸指标缓存。
- 数据版本按域拆分（contract/project/cost/fund/rd/asset），写操作只递增所属域；配合 single-flight 锁避免缓存击穿。
- 余额类指标支持 `asOf`；流量类按业务日期区间。期初记录参与余额，默认排除在期间趋势之外。
- 返回结构统一带 `definition/sources/drilldown/scope/asOf`，下钻明细合计必须与指标值一致（比率指标返回分子、分母）。

### 6.3 审计与审批

- `@Audited(action, bizType)` + AOP；每类实体配置 `AuditProjection` 字段白名单，永不落 `password_hash`、令牌、Session；手机号/邮箱/税号按规则脱敏。
- 审计日志只追加：数据库触发器覆盖 UPDATE/DELETE，并增加 TRUNCATE 语句级触发器；应用数据库角色仅授予 INSERT/SELECT，撤销 UPDATE/DELETE/TRUNCATE。
- `approval_record` 记录每次提交/审核/驳回/作废（单据类型、ID、动作、人、时间、原因、快照），只追加；三张单据表的 `approved_by/confirmed_by` 与 `submitted_by` 由数据库 CHECK 保证不同人。
- 导入、批量撤销、附件删除、作废/红冲、登录失败、越权 404 都落审计。
- 审计查询与导出受 `audit.view` 权限约束；一期审计为部门级可见，后续若需范围隔离再加。审批记录查询按单据类型映射模块范围，不能只凭 `approval.view` 枚举全部单据。
- 迁移脚本创建独立应用数据库角色，仅授予 `audit_log`/`approval_record` 的 INSERT/SELECT，撤销 UPDATE/DELETE/TRUNCATE；应用不以表 owner 连接。每类实体的审计投影白名单在实现时逐项列出（至少排除 `password_hash`、令牌、Session、完整税号/手机号/邮箱）。

### 6.4 Excel 导入

两阶段 + 期初审核：

1. **校验**：解析文件 → 字段/必填/枚举/日期/金额 → 编号重复 → 关联对象存在性 → **逐行数据范围校验** → 合同分配/预算合计 → 错误/警告报告（`import_row`）。
2. **目标模块权限**：`bizType → 目标模块写权限` 映射（例如 CONTRACT → `contract.create`、ASSET → `asset.edit`）；导入确认时逐类型校验，`import.execute` 不是万能写权限。
3. **审核**：普通批次直接确认；`opening=true` 的期初批次进入 `PENDING_APPROVAL`，需 `import.opening_approve` 权限审核后进入 `APPROVED`；`submitted_by` 与 `approved_by` 必须不同（数据库 CHECK）。审核记录写入 `approval_record`；导入的预算/收入在该步骤补 `approved_by/confirmed_by`。
4. **写入**：`UPDATE import_batch SET status='IMPORTING' WHERE id=? AND status='VALIDATED'/'APPROVED'` 做 CAS；逐行独立事务写入；每写入一个对象，向 `import_object_ledger(batch_id, biz_type, biz_id)` 记账；失败行可下载重传。
5. **撤销**：不做物理删除；按 ledger 定位批次对象。财务台账（成本/收入/流水/结算/折旧）整批 **VOID/红冲**；主数据（项目/合同/变更/预算/资产/往来单位）在无下游引用时通过专用撤销路径删除，否则拒绝（ADR-0008 修订）。撤销前做全量下游引用预检。
6. **原文件**：`import_batch` 保存原文件 `storage_key/content_hash`，可重新下载复核；`file/rows/errors` 子资源与批次详情使用同一创建人 + 范围判定。
7. **编号**：导入外部编号后，把流水号高水位回写 `number_sequence`，避免后续新编号冲突。

### 6.5 编号

- `next_number(biz_type, period)` 使用 PostgreSQL `INSERT ... ON CONFLICT DO UPDATE ... RETURNING` 原子取号。
- 编号规则限制 `prefix + 日期段 + 流水位数 ≤ 32`，日期段只允许 `YYYY / YYYYMM / YYYYMMDD`。
- 导入保留外部编号：先查重；成功后把流水号最大值回写序列。

### 6.6 附件

- `StorageService`：`put/get/delete`；本地实现路径 `/data/attachments/{bizType}/{yyyy}/{MM}/{uuid}`。
- 单文件 50MB；扩展名白名单 + magic bytes/内容类型校验；zip/docx/xlsx 限制解压后大小；图片重编码。
- `attachment.content_hash` 去重；文件名取 basename、剥离 CR/LF/引号；下载固定 `Content-Disposition: attachment` + `X-Content-Type-Options: nosniff`。
- 上传、列表、下载、删除都经 `biz_type → (module, resolver, permission, scope)` 注册表校验目标对象；未注册类型直接 404。
- 业务附件删除使用 `deleted_at` 软删除并审计；物理文件由清理任务延迟回收，不做即时硬删。

### 6.7 并发与一致性

- 可编辑主表带 `version` 乐观锁；`budget_version/contract_change/project_forecast/annual_target/rd_deliverable` 已补 `version`。
- 审核使用 CAS：`UPDATE ... SET status='APPROVED' WHERE id=? AND status='SUBMITTED'`，0 行返回 409。
- 固定锁顺序：项目 → 合同 → 预算/变更；合同分配校验与变更审批同一事务并锁合同行。
- 合同有效金额、应收应付、项目成本均为视图/指标层计算，不冗余双写。
- 作废/红冲：`status=VOID` 或负数反向记录；`reversal_of_id` 建立追溯；已生效记录不可改金额。

### 6.8 时间、期间与 as-of

- 业务日期由用户录入；期间 `YYYY-MM`，Asia/Shanghai；统计区间左闭右开。
- 流量指标按业务日期；余额指标支持 `asOf`，用业务日期 + `voided_at`/`confirmed_at` 还原时点。
- 期初 `is_opening=true` 参与余额与累计，不参与期间趋势；视图输出 `opening_*` 列供隔离。
- 归档/终止记录时间、操作人、原因；归档后写入拒绝，必要的收付款走“仅财务级”例外并审计。

### 6.9 导出

- 列表导出走服务端流式 Excel；超过 5 万行或报表导出转异步任务，新增 `POST /exports`、`GET /exports/{id}`、下载端点。
- 导出任务保存操作人、范围指纹、口径与数据截至；下载校验属主 + 当前范围，防止他人通过任务 ID 下载全量文件。
- 导出必须带数据范围与口径页签（生成时间、操作人、数据截至）。
- 导出文件落临时存储，7 天后清理。

### 6.10 合同关系图谱

- `GET /api/graph/contracts/{id}?depth=1|2&types=&projectId=`；节点上限 200，超出截断并返回 `truncated=true`。
- 节点：合同、项目、研发项目、往来单位、研发成果；边携带关系类型与金额（有效、已结算、已收付）。
- 同一合同只出现一个节点；补充协议以变更记录挂在合同节点上。
- 前端 G6 力导向；支持展开/收起、缩放、拖拽、按项目/类型筛选、点击节点/连线打开详情抽屉。
- 图谱逐节点执行数据范围过滤，根对象越权返回 404。

## 7. 部署、备份与恢复

```mermaid
flowchart TB
    subgraph Host[内网单机 Linux]
        NG[Nginx<br/>443 TLS]
        APP[ops-app<br/>Spring Boot :10080]
        PG[(postgres:16<br/>volume pgdata)]
        RD[(redis:7)]
        VOL[[volume attachments]]
        BK[backup cron<br/>pg_dump + tar + manifest]
    end
    NG --> APP
    APP --> PG
    APP --> RD
    APP --> VOL
    BK --> PG
    BK --> VOL
```

- 四个服务：`nginx`、`app`、`postgres`、`redis`；数据库与 Redis 不对外暴露。
- 备份：每日 02:00 以同一时间切点生成 `pg_dump -Fc`、附件 `tar` 和 SHA-256 清单；保留 30 天；复制到异机/离线介质并加密。
- 恢复：脚本校验行数、外键、附件清单差异与抽样下载；每周演练并记录。RPO ≤ 24h，RTO ≤ 4h。
- 日志：应用 JSON 日志 90 天；Nginx access/error 独立卷；备份失败告警。

## 8. 非功能落地

| 目标 | 实现手段 |
|---|---|
| 列表 < 2s | 分页 + 覆盖索引；列表只查必要字段；避免 N+1 |
| 图表 < 3s | 指标视图 + 期间/状态部分索引；按域缓存 + single-flight；必要时物化视图 |
| 50 并发 | 单体 + Hikari 20；无长事务；导入分批提交；导出异步 |
| 10 万流水 | `cost_record(project_id, cost_date) where status='ACTIVE'`、`cash_record(contract_id, direction, transaction_date) where status='ACTIVE'`、`revenue_record(contract_id, confirmation_status, revenue_date) where status='ACTIVE'` |
| 安全 | BCrypt、会话吊销、CSRF、权限点 + 范围、上传校验、审计脱敏、备份加密 |
| 可维护 | Flyway 版本化、字典、指标注册表、导入模板版本、模块边界 ArchUnit |

## 9. 工程规范

- Flyway `V{n}__{desc}.sql`；迁移文件内不写 `BEGIN/COMMIT`，由 Flyway 管理事务；历史数据导入单独迁移，导入后重置 identity 序列。基线已拆为 V1–V10（core / project-contract-budget-cost / fund-rd-views / triggers / seed / db-app-role / archive-terminate-guards / counterparty-auto-code / contract-relation-outsource-of / outsource-relation-checks），并在 PostgreSQL 16 上按序执行通过。
- API 错误：RFC 7807 `application/problem+json`，含 `code`、`detail`、`fieldErrors`。
- 测试：单元覆盖金额/范围/状态机/导入；集成用 Testcontainers；端到端覆盖关键链路；权限矩阵与越权 404 必须有矩阵测试。
- 代码质量：后端 Spotless + Checkstyle + ArchUnit；前端 ESLint + Prettier；CI 通过编译、单测、迁移校验。
- 种子：`db/seed.sql` 含部门、角色、权限目录、角色权限映射、字典、编号规则；演示数据单独维护。

## 10. 明确不做（P2 及以后）

- 多级审批流、审批代理、可配置流程。
- 回款逐笔核销与节点级账龄。
- 自动折旧计提、自动成本分摊规则引擎。
- 经营预测、AI 分析、现金流预测。
- 与财务系统、银行、电子签章的实时集成。
- 多部门/多公司租户切换与合并报表。
- 移动端 App；一期桌面优先响应式 Web。
