# API 概要设计（v1.1）

> 基地址 `/api`。所有接口返回 JSON；错误返回 RFC 7807 `application/problem+json`。认证使用 HttpOnly Session Cookie，写请求必须带 `X-XSRF-TOKEN`。所有读取接口都受 `ScopeContext` 约束，越权对象一律 404。**写接口若带项目/合同/资产等目标对象，必须先 `assertWritable` 校验该对象在调用者范围内**（成员、关系、成果应用、成本分摊、附件、结算、收付款尤其如此）。权限码见 [db/seed.sql](../../db/seed.sql) 与 [01-architecture.md](01-architecture.md) §6.1。

## 1. 通用约定

### 1.1 请求

- 分页参数：`page`（从 1 开始）、`size`（默认 20，最大 200）、`sort`（如 `signDate,desc`）。
- 期间参数：`periodStart`、`periodEnd`（`YYYY-MM-DD`，左闭右开）。
- 日期时间：ISO 8601，业务日期使用 `YYYY-MM-DD`。
- 金额：字符串化的十进制数（避免 JS 浮点误差），如 `"1234567.89"`。
- 乐观锁：可编辑实体在请求体中带 `version`；冲突返回 `409 VERSION_CONFLICT`。

### 1.2 响应

```json
{
  "items": [],
  "total": 0,
  "page": 1,
  "size": 20
}
```

错误示例：

```json
{
  "type": "https://ops.local/problems/validation",
  "title": "参数校验失败",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "detail": "合同分配合计超过合同有效金额",
  "fieldErrors": [{ "field": "allocatedAmount", "message": "合计 120 万 > 有效金额 100 万" }]
}
```

### 1.3 状态码与业务码

| HTTP | 场景 | 业务码示例 |
|---|---|---|
| 400 | 参数/业务校验失败 | `VALIDATION_ERROR`、`ALLOCATION_EXCEEDED`、`RELATION_REQUIRED`、`RELATION_ALLOCATION_EXCEEDED`、`RELATION_TYPE_MISMATCH`、`BUDGET_SUM_MISMATCH`、`PAYMENT_EXCEEDS_CONTRACT` |
| 401 | 未登录/会话过期 | `UNAUTHENTICATED` |
| 403 | 无权限/CSRF 失败/强制改密 | `FORBIDDEN`、`CSRF_INVALID`、`PASSWORD_CHANGE_REQUIRED` |
| 404 | 对象不存在或越权（不泄露存在性） | `NOT_FOUND` |
| 409 | 版本冲突/状态不允许/已生效不可改 | `VERSION_CONFLICT`、`INVALID_TRANSITION`、`IMMUTABLE_DOCUMENT`、`BATCH_NOT_APPROVED` |
| 422 | 导入校验失败/期初未审核 | `IMPORT_VALIDATION_FAILED`、`OPENING_APPROVAL_REQUIRED` |
| 422 | 红冲缺少反向关联 | `REVERSAL_REQUIRED` |

## 2. 认证与用户

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| GET | `/auth/csrf` | 获取 CSRF token 并下发 Cookie | 匿名 |
| POST | `/auth/login` | 登录 `{username,password}` | 匿名 |
| POST | `/auth/logout` | 退出 | 登录 |
| GET | `/auth/me` | 当前用户、角色、权限码、菜单 | 登录 |
| POST | `/auth/change-password` | `{oldPassword,newPassword}` | 登录 |
| GET | `/users` | 用户列表（关键字、状态） | `system.user` |
| POST | `/users` | 新建用户 | `system.user` |
| PUT | `/users/{id}` | 编辑/停用/启用 | `system.user` |
| POST | `/users/{id}/reset-password` | 重置密码（强制下次改密，递增 auth_version 并吊销会话） | `system.user` |
| POST | `/users/{id}/force-logout` | 强制下线全部会话 | `system.user` |
| GET | `/users/{id}/sessions` | 查看活跃会话（不返回令牌） | `system.user` |
| GET | `/users/lookup` | 人员选择器，按姓名/账号，最多 50 条 | 登录 |
| GET | `/roles` | 角色列表 | `system.user` |
| PUT | `/roles/{id}/permissions` | 覆盖角色权限点 | `system.user` |
| GET | `/permissions` | 权限目录 | `system.user` |

## 3. 基础主数据

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| GET | `/counterparties` | 往来单位列表；`role=customer\|supplier`、关键字、状态 | `contract.view` |
| POST | `/counterparties` | 新建 | `contract.create` |
| GET | `/counterparties/{id}` | 详情（含合同/项目引用统计） | `contract.view` |
| PUT | `/counterparties/{id}` | 编辑/停用 | `contract.update` |
| GET | `/dictionaries` | `types=COST_CATEGORY,PROJECT_SOURCE,...` | 登录 |
| POST | `/dictionaries` | 新增字典项 | `system.dict` |
| PUT | `/dictionaries/{id}` | 编辑/启用停用 | `system.dict` |
| GET | `/number-rules` | 编号规则列表（只读） | 登录 |
| PUT | `/number-rules/{bizType}` | 修改前缀/位数（后续迭代） | `system.dict` |
| GET | `/annual-targets/{year}` | 年度经营目标 | `dashboard.view` |
| PUT | `/annual-targets/{year}` | 维护目标 | `system.target` |

往来单位编码由服务端按 `COUNTERPARTY` 编号规则生成（`WL` + 年份 + 4 位流水），请求体不接收 `code`，更新路径也不能修改编码。项目（`XM`）与合同（`HT`）同样由服务端自动编码。

## 4. 项目

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| GET | `/projects` | 列表：类型、状态、负责人、客户、期间、关键字 | `project.view` |
| POST | `/projects` | 新建 | `project.create` |
| GET | `/projects/{id}` | 详情（基本信息 + 汇总指标） | `project.view` |
| PUT | `/projects/{id}` | 编辑（类型仅在 PENDING 可改） | `project.update` |
| POST | `/projects/{id}/status` | `{targetStatus, reason, force?}` 状态迁移 | `project.update`，强制需 `force.status_change` |
| POST | `/projects/{id}/archive` | 归档 | `project.archive` |
| GET | `/projects/{id}/overview` | 收入、成本、预算、利润、应收、回款摘要 | `project.view` |
| GET | `/projects/{id}/members` | 成员列表 | `project.view` |
| POST | `/projects/{id}/members` | `{userId, memberRole}`；目标项目须在范围内 | `project.member` |
| DELETE | `/projects/{id}/members/{userId}` | 移除成员；目标项目须在范围内 | `project.member` |
| GET | `/projects/{id}/relations` | 项目关系 | `project.view` |
| POST | `/projects/{id}/relations` | `{relatedProjectId, relationType}`；两端项目都须在范围内 | `project.member` |
| GET | `/projects/{id}/forecasts` | 预计成本/收入历史 | `project.view` |
| POST | `/projects/{id}/forecasts` | 新增一期预计 | `project.update` |
| GET | `/projects/{id}/progress` | 项目进度历史 | `project.view` |
| POST | `/projects/{id}/progress` | 更新进度 `{period, progressPercent, remark}` | `project.progress` |
| GET | `/projects/{id}/rd-profile` | 研发项目扩展档案 | `rd.view` |
| PUT | `/projects/{id}/rd-profile` | 维护研发方向/目标/路线/成熟度 | `rd.profile` |
| GET | `/projects/{id}/capital-profile` | 资本项目扩展档案 | `asset.view` |
| PUT | `/projects/{id}/capital-profile` | 维护投资类别/计划/效益/完成度 | `asset.edit` |
| GET | `/projects/{id}/analysis` | 项目经营分析（指标 + 趋势） | `project.view` |
| GET | `/projects/{id}/contracts` | 关联合同及分配 | `contract.view` |
| GET | `/projects/export` | 导出项目台账 | `project.export` |

## 5. 合同

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| GET | `/contracts` | 列表：类型、方向、状态、负责人、期间、关键字 | `contract.view` |
| POST | `/contracts` | 新建 | `contract.create` |
| GET | `/contracts/{id}` | 详情（有效金额、已结算、已收付） | `contract.view` |
| PUT | `/contracts/{id}` | 编辑（金额只改原值；有效金额不可改） | `contract.update` |
| POST | `/contracts/{id}/status` | 状态迁移 `{targetStatus, reason}`；终止需 `contract.terminate` | `contract.update` / `contract.terminate` |
| GET | `/contracts/{id}/projects` | 项目关联与分配 | `contract.view` |
| PUT | `/contracts/{id}/projects` | 批量覆盖关联与分配（事务校验合计） | `contract.update` |
| GET | `/contracts/{id}/changes` | 变更列表 | `contract.view` |
| POST | `/contracts/{id}/changes` | 新建变更（草稿） | `contract.change` |
| PUT | `/contracts/{id}/changes/{changeId}` | 编辑草稿/被驳回变更 | `contract.change` |
| POST | `/contracts/{id}/changes/{changeId}/submit` | 提交审核 | `contract.change` |
| POST | `/contracts/{id}/changes/{changeId}/approve` | 审核通过（审核人 ≠ 提交人）；外委减额变更须保证累计付款不超过变更后金额，否则 `PAYMENT_EXCEEDS_CONTRACT` | `approve.contract_change` |
| POST | `/contracts/{id}/changes/{changeId}/reject` | 驳回 `{reason}` | `approve.contract_change` |
| GET | `/contracts/{id}/milestones` | 履约节点 | `contract.view` |
| POST | `/contracts/{id}/milestones` | 新增节点 | `milestone.manage` |
| PUT | `/contracts/{id}/milestones/{milestoneId}` | 编辑节点；已完成节点只能改验收结果/备注 | `milestone.manage` |
| DELETE | `/contracts/{id}/milestones/{milestoneId}` | 删除节点；已完成或被收付款引用的节点不可删除 | `milestone.manage` |
| POST | `/contracts/{id}/milestones/generate` | 按期间按月生成节点 `{milestoneType, fromMonth, toMonth, totalAmount}`；金额等分、末月吸收尾差；同期同类型已存在时拒绝 | `milestone.manage` |
| GET | `/contracts/{id}/relations` | 合同关联；外委合同返回关联承揽合同及分配，承揽合同只读返回关联外委 | `contract.view` |
| POST | `/contracts/{id}/relations` | 外委合同新增承揽关联 `{relatedContractId, allocatedAmount?, allocatedRatio?, description?}` | `contract.update` |
| PUT | `/contracts/{id}/relations/{relationId}` | 编辑外委分配金额/比例与说明 | `contract.update` |
| DELETE | `/contracts/{id}/relations/{relationId}` | 解除关联 | `contract.update` |
| GET | `/contracts/{id}/settlements` | 结算记录列表 | `contract.view` |
| POST | `/contracts/{id}/settlements` | 新增结算 `{settlementDate, amount, stage, basis}` | `settlement.manage` |
| PUT | `/contracts/{id}/settlements/{settlementId}` | 编辑 ACTIVE 结算 | `settlement.manage` |
| POST | `/contracts/{id}/settlements/{settlementId}/void` | 作废结算 `{reason}` | `settlement.manage` |
| GET | `/contracts/{id}/receivable` | 应收/预收摘要（含期初拆分） | `fund.view` |
| GET | `/contracts/{id}/payable` | 应付/预付摘要（含期初拆分） | `fund.view` |
| GET | `/contracts/{id}/approvals` | 合同变更审批历史 | `approval.view` |
| GET | `/contracts/export` | 导出合同台账 | `contract.export` |

合同请求字段（v1.1）：`contractType`、`contractDirection`、`customerId`（收入合同必填）、`supplierId`（支出合同必填）、`originalAmount`、`taxStatus`、`ownerId` 等。`customerId` 与 `supplierId` 不得同时存在。新建外委合同时可带 `relations: [{relatedContractId, allocatedAmount?, allocatedRatio?, description?}]`，至少一条，服务端与合同创建在同一事务写入；`PUT /contracts/{id}` 不接收 `relations`，关联调整走 `/relations` 子资源。

## 6. 关联图谱

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| GET | `/relations/graph` | 合同-合同全局关联图（承揽/外委）；返回 `nodes/edges/truncated` | `contract.view` + `contract.graph` |

查询参数：`keyword`、`contractStatus`、`ownerId`、`contractId`（聚焦一份合同）、`includeIsolated`（默认 `false`，只返回至少有一条合同关联的合同）。节点上限 200、边上限 500，超出时 `truncated=true`；节点与边均按合同数据范围过滤，边两端合同都可见才返回。合同类型由双列布局固定区分（承揽/外委），不再作为筛选条件。

节点结构（只有合同节点）：

```json
{
  "id": "CONTRACT:123",
  "kind": "CONTRACT",
  "bizId": 123,
  "code": "HT20260001",
  "name": "XX 外委合同",
  "subType": "OUTSOURCE",
  "status": "ACTIVE",
  "direction": "OUT",
  "amount": "600000.00"
}
```

边结构：`{id, relationId, source, target, relationType, allocatedAmount, allocatedRatio, contractAmount, weight, description}`；`source` 为外委合同，`target` 为承揽合同，`relationType` 固定 `OUTSOURCE_OF`；`contractAmount` 为外委合同有效金额，`weight` 为外委分配金额，未填金额时按 `allocatedRatio × contractAmount` 折算。

以下合同中心/项目中心图谱接口为后续迭代规划，当前未实现：

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| GET | `/graph/contracts/{id}` | `depth=1\|2`、`types=`、`includeAmounts=true` | `contract.graph` |
| GET | `/graph/projects/{id}` | 以项目为根展开合同与往来单位 | `contract.graph` |

## 7. 预算

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| GET | `/projects/{id}/budgets` | 预算版本列表 | `budget.view` |
| POST | `/projects/{id}/budgets` | 新建草稿版本（自动版本号） | `budget.edit` |
| GET | `/budgets/{id}` | 版本详情 + 明细 | `budget.view` |
| PUT | `/budgets/{id}` | 编辑草稿（明细批量覆盖） | `budget.edit` |
| POST | `/budgets/{id}/submit` | 提交审核 | `budget.edit` |
| POST | `/budgets/{id}/approve` | 审核通过（旧批准版本自动 SUPERSEDED） | `approve.budget` |
| POST | `/budgets/{id}/reject` | 驳回 | `approve.budget` |
| GET | `/budgets/{id}/export` | 导出预算表 | `budget.view` |

## 8. 成本

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| GET | `/costs` | 列表：项目、合同、分类、期间、供应商、状态 | `cost.view` |
| POST | `/costs` | 录入成本 | `cost.create` |
| GET | `/costs/{id}` | 详情 | `cost.view` |
| PUT | `/costs/{id}` | 编辑（已作废不可改；金额变更走红冲） | `cost.update` |
| POST | `/costs/{id}/void` | 作废 `{reason}`；负数红冲另行录入 | `cost.void` |
| GET | `/costs/summary` | 按项目/分类/期间汇总 | `cost.view` |
| POST | `/cost-allocations` | 跨项目分摊：`{originalAmount, ruleDescription, category, date, lines:[{projectId, amount}]}` | `cost.create` |
| GET | `/cost-allocations/{id}` | 分摊头与子记录 | `cost.view` |
| GET | `/costs/export` | 导出成本明细 | `cost.export` |

## 9. 收入与资金

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| GET | `/revenues` | 收入确认列表 | `fund.view` |
| POST | `/revenues` | 新建收入确认（DRAFT） | `revenue.create` |
| GET | `/revenues/{id}` | 详情 | `fund.view` |
| PUT | `/revenues/{id}` | 编辑草稿/驳回 | `revenue.update` |
| POST | `/revenues/{id}/submit` | 提交审核 | `revenue.create` |
| POST | `/revenues/{id}/approve` | 审核确认（审核人 ≠ 提交人） | `approve.revenue` |
| POST | `/revenues/{id}/reject` | 驳回 | `approve.revenue` |
| POST | `/revenues/{id}/void` | 作废（仅 CONFIRMED，留痕） | `revenue.void` |
| GET | `/cash-records` | 资金流水列表；筛选 `contractId/from/to/direction/cashType/page/size` | `fund.view` |
| GET | `/cash-records/summary` | 按合同汇总 ACTIVE 流水的 `{totalIn, totalOut}`；含期初、红冲净额 | `fund.view` |
| POST | `/cash-records` | 录入收付款 `{contractId, projectId?, milestoneId?, cashType, amount, transactionDate, paymentMethod?, description?}`；方向由合同类型带出；外委累计付款超有效金额返回 `400 PAYMENT_EXCEEDS_CONTRACT` | `cash.create` |
| PUT | `/cash-records/{id}` | 编辑 ACTIVE 记录（有有效红冲时禁止）；外委累计付款超有效金额同样阻断 | `cash.update` |
| POST | `/cash-records/{id}/void` | 作废 `{reason, version}`；有有效红冲时禁止 | `cash.void` |
| POST | `/cash-records/{id}/reverse` | 红冲 `{reason, transactionDate?}`；生成一条负数记录指向原记录，同一原记录只能红冲一次 | `cash.create` |
| GET | `/fund/summary` | 应收、应付、预收、预付、回款、现金流；支持 `asOf` | `fund.view` |
| GET | `/fund/receivables` | 应收明细（合同级，含期初拆分） | `fund.view` |
| GET | `/fund/payables` | 应付明细（合同级，含期初拆分） | `fund.view` |
| GET | `/fund/export` | 导出资金报表 | `fund.export` |

## 10. 工时、研发、资产

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| GET | `/labor-hours` | 工时列表（项目、人员、期间） | `cost.view` |
| POST | `/labor-hours` | 录入工时 | `cost.create` |
| GET | `/labor-rates` | 费率列表 | `cost.view` |
| POST | `/labor-rates` | 维护费率 | `system.dict` |
| GET | `/labor-hours/summary` | 工时汇总与“工时 × 费率”测算 | `cost.view` |
| GET | `/rd/deliverables` | 研发成果列表 | `rd.view` |
| POST | `/rd/deliverables` | 新建成果 | `rd.edit` |
| GET | `/rd/deliverables/{id}` | 详情 + 应用项目 | `rd.view` |
| PUT | `/rd/deliverables/{id}` | 编辑 | `rd.edit` |
| POST | `/rd/deliverables/{id}/applications` | 关联应用项目 | `rd.edit` |
| DELETE | `/rd/deliverables/{id}/applications/{projectId}` | 解除应用 | `rd.edit` |
| GET | `/rd/summary` | 研发投入与成果应用率 | `rd.view` |
| GET | `/assets` | 资产台账 | `asset.view` |
| POST | `/assets` | 新建资产 | `asset.edit` |
| GET | `/assets/{id}` | 详情 + 使用 + 折旧 | `asset.view` |
| PUT | `/assets/{id}` | 编辑 | `asset.edit` |
| GET | `/assets/{id}/usages` | 使用关联 | `asset.view` |
| POST | `/assets/{id}/usages` | 新增使用关联 | `asset.edit` |
| DELETE | `/assets/{id}/usages/{usageId}` | 解除使用关联 | `asset.edit` |
| GET | `/assets/{id}/depreciations` | 折旧记录（含作废/红冲） | `asset.view` |
| POST | `/assets/{id}/depreciations` | 录入折旧（含分摊） | `asset.edit` |
| POST | `/assets/{id}/depreciations/{recordId}/void` | 作废折旧 `{reason}` | `asset.edit` |
| POST | `/assets/{id}/dispose` | 处置资产 `{disposalDate, amount, reason}` | `asset.dispose` |
| GET | `/assets/summary` | 原值、净值、折旧、利用率 | `asset.view` |
| GET | `/assets/export` | 导出资产台账 | `asset.export` |

## 11. 驾驶舱与经营分析

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| GET | `/dashboard/summary` | 四层驾驶舱；参数 `year/quarter/month/managerId/projectType/asOf` | `dashboard.view` |
| GET | `/dashboard/metrics/{code}` | 单指标取值、口径、来源、范围、`asOf`、下钻参数 | `dashboard.view` |
| GET | `/dashboard/metrics/{code}/drilldown` | 指标下钻明细；同时校验底层模块 view 权限 | `dashboard.view` + 模块 view |
| GET | `/dashboard/export` | 导出驾驶舱（含口径页签） | `dashboard.view` + `report.export` |
| GET | `/analytics/dashboard/income-expense` | 已实现：月度实际回款/付款、计划回款；参数 `year`、`month?`；按 `Module.FUND` 数据范围 | `dashboard.view` |
| GET | `/analytics/dashboard/sales-execution` | 已实现：承揽合同执行表（前 20，按本年回款降序）；参数 `year` | `dashboard.view` + `contract.view` + `fund.view` |
| GET | `/analytics/dashboard/milestones` | 已实现：计划回款下钻；参数 `from/to`（`YYYY-MM`） | `dashboard.view` + `contract.view` |
| GET | `/analytics/contracts/{id}/execution` | 已实现：承揽合同执行视图（C13–C17）；仅 `SALES`；不可见外委不计入并返回数量 | `contract.view` |
| GET | `/reports/{reportCode}` | 报表数据，`reportCode` 见下表 | `report.view` |
| GET | `/reports/{reportCode}/export` | 导出 Excel（含口径页签） | `report.export` |
| GET | `/data-completeness` | 数据异常检查结果 | `report.view` |

报表编码：

| 编码 | 报表 |
|---|---|
| `DEPT_OVERVIEW` | 部门经营总览 |
| `PROJECT_PROFIT` | 项目经营利润分析 |
| `CONTRACT_EXECUTION` | 合同金额及执行情况 |
| `OUTSOURCE_RATIO` | 承揽与外委比例 |
| `COST_STRUCTURE` | 项目成本结构 |
| `BUDGET_EXECUTION` | 项目预算执行 |
| `AR_AP` | 应收账款与回款 / 应付与付款 |
| `RD_CONVERSION` | 研发投入及成果转化 |
| `CAPITAL_UTILIZATION` | 资本投入及资产利用 |
| `MONTHLY_REVIEW` | 月度经营分析报告 |

通用参数：`year`、`quarter`、`month`、`projectId`、`managerId`、`contractType`、`periodStart`、`periodEnd`、`asOf`。

### 异步导出

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| POST | `/exports` | 创建导出任务 `{resource, params, format}`；保存操作人、范围指纹、口径 | 对应 `*.export` + view |
| GET | `/exports/{id}` | 任务状态与进度 | 属主 |
| GET | `/exports/{id}/download` | 下载；校验属主 + 当前范围 | 属主 + 范围 |

超过 5 万行或报表导出统一走异步任务；文件 7 天后清理。

## 12. Excel 导入

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| GET | `/imports/templates/{bizType}` | 下载模板（`version` 可选） | `import.execute` |
| POST | `/imports` | 上传并校验：multipart `file` + `bizType` + `templateVersion` + `opening=false`；逐行校验数据范围 | `import.execute` |
| GET | `/imports` | 批次列表（按创建人 + 数据范围过滤） | `import.view` |
| GET | `/imports/{id}` | 批次详情与统计（范围校验） | `import.view` |
| GET | `/imports/{id}/file` | 下载原始文件（复核用，范围校验） | `import.view` |
| GET | `/imports/{id}/rows` | 行结果（成功/失败/警告），分页 | `import.view` |
| GET | `/imports/{id}/errors` | 下载错误行 Excel | `import.view` |
| POST | `/imports/{id}/approve` | 期初批次审核（补 approved_by/confirmed_by） | `import.opening_approve` |
| POST | `/imports/{id}/confirm` | 确认写入（逐行事务，CAS 状态迁移） | `import.execute` |
| POST | `/imports/{id}/revoke` | 撤销批次：整批 VOID/红冲，不物理删除；需无下游引用 | `import.revoke` |

导入 `bizType`：`PROJECT`、`CONTRACT`、`CONTRACT_CHANGE`、`BUDGET`、`COST`、`REVENUE`、`CASH`、`SETTLEMENT`、`ASSET`、`COUNTERPARTY`。`opening=true` 仅允许 `BUDGET/COST/REVENUE/CASH/ASSET/COUNTERPARTY`。

导入确认时按 `bizType → 目标模块写权限` 逐类校验（例如 `CONTRACT → contract.create`、`ASSET → asset.edit`）；`import.execute` 不是万能写权限。每个写入对象登记到 `import_object_ledger`，撤销按台账执行。

导入顺序约束：`CONTRACT` 只能先导为 DRAFT，再导入/建立项目关联，最后激活；`BUDGET/REVENUE` 只能先导为 DRAFT，再走提交/审核。直接导入 APPROVED/CONFIRMED 会被数据库触发器拒绝。

## 13. 附件与审计

| 方法 | 路径 | 说明 | 权限 |
|---|---|---|---|
| POST | `/attachments` | multipart `file` + `bizType` + `bizId` | 对应模块编辑权限 |
| GET | `/attachments` | 按 `bizType + bizId` 列表 | 对应模块查看权限 |
| GET | `/attachments/{id}/download` | 下载（校验数据范围） | 对应模块查看权限 |
| DELETE | `/attachments/{id}` | 删除（留审计） | 对应模块编辑权限 |
| GET | `/audit-logs` | 审计查询：用户、业务对象、期间 | `audit.view` |
| GET | `/audit-logs/{id}` | 单条详情（前后值，已脱敏） | `audit.view` |
| GET | `/audit-logs/export` | 导出审计日志 | `audit.export` |
| GET | `/approvals` | 审批记录（`docType`、`docId`、期间）；按单据类型反查对象并应用数据范围 | `approval.view` + 对象 view |
| GET | `/approvals/{id}` | 单条审批详情（含快照）；越权 404 | `approval.view` + 对象 view |

## 14. 并发与幂等

- 所有状态迁移接口要求请求体带 `expectedStatus`，与当前状态不符返回 `409 INVALID_TRANSITION`，避免双击/重放。
- 审核接口使用 CAS：`UPDATE ... WHERE id=? AND status='SUBMITTED'`，0 行返回 409；重复审核不重复写审计。
- 导入 `confirm` 与 `revoke` 以批次状态机 + CAS 保证幂等；撤销是整批 VOID/红冲，不是物理删除。
- 附件上传使用内容 SHA-256 去重；同一业务对象重复文件返回已有记录（`200`），新记录返回 `201`。物理文件按内容哈希存于 `ops.attachment.root/blobs/xx/yy/<hash>`，`storage_key` 只是每条记录的逻辑键，因此同一文件可挂到多个业务对象。删除为软删（`deleted_at`），文件不立即回收。
- M1 支持的附件目标：`PROJECT`、`CONTRACT`、`CONTRACT_CHANGE`；其余 `bizType` 在其模块落地前返回 `400 UNSUPPORTED_BIZ_TYPE`。上传需 `attachment.upload` + 目标模块编辑权限；查看/下载需目标模块查看权限；写路径校验数据范围，越权 404。
- 红冲/退款：金额为负数的流水必须带 `reversalOfId` 或 `reason`；同一原记录不得被重复全额冲销。
- 余额类接口支持 `asOf`；流量类按 `periodStart/periodEnd`。
