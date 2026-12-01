# 多智能体设计评审报告

> 评审对象：部门经营管理平台设计基线（[01](01-architecture.md)–[06](06-roadmap.md)、[GLOSSARY](../../GLOSSARY.md)、[ADR](../../docs/adr/README.md)、[schema.sql](../../db/schema.sql)、[seed.sql](../../db/seed.sql)）。
> 评审方式：5 个只读评审智能体并行，分别覆盖领域模型、指标口径、架构安全、PRD 覆盖度、数据库 SQL；由主会话对每条结论回原文核验、去重、降级。评审对象是设计，不是代码。

## 修订状态（2026-12-01）

§5 的六项决策已全部采纳，设计基线升至 v1.1。P1 对应修订如下，待定向复审确认：

| P1 | v1.1 处理 |
|---|---|
| P1-1 数据范围 | [01 §6.1/6.2](01-architecture.md)、ADR-0017；范围码/缓存指纹/读取守卫 |
| P1-2 导入绕过范围/审核 | ADR-0008 修订；`import_batch` 原文件/期初审核字段；01 §6.4 |
| P1-3 会话吊销 | 01 §6.1；`app_user.auth_version/failed_login_count/locked_until` |
| P1-4 审计 | 01 §6.3；`approval_record`；审计脱敏/TRUNCATE 触发器 |
| P1-5 状态机/不可变 | `budget_version.status` 增 `REJECTED`；驳回字段；不可变/禁删触发器 |
| P1-6 合同主体 | `customer_id/supplier_id` + CHECK；ADR-0012 修订 |
| P1-7 资本化 | `cost_record.is_capitalized/asset_id`；ADR-0015；P02/D01 排除 |
| P1-8 退款/红冲 | 金额允许负数 + `reversal_of_id/voided_*`；应收应付按净额；ADR-0008 |
| P1-9 指标口径 | [03 v1.1](03-metric-dictionary.md)；新增 `v_project_payable`、`v_project_depreciation`、`v_project_cost` |
| P1-10 研发/资本模型 | `rd_project_profile`、`capital_project_profile`、`project_progress`；04/05/06 同步 |

未完成：定向复审、应用代码实现、修订后 schema 的 PostgreSQL 执行验证（本轮已做静态审查）。

### v1.2 收口（2026-12-01，第二轮定向复审后）

三份定向复审确认：P1-6、P1-10 已关闭；P1-1/2/3/4/5/7/8/9 部分关闭。v1.2 追加：

- 写路径 `assertWritable`：成员/关系/成果应用/成本分摊/附件/结算均校验目标对象（P1-1）。
- 指标按来源模块解析 ScopeContext，缓存键加入 module（P1-1）。
- `import_object_ledger` 批次台账；`import_batch.submitted_by` + 审核人 ≠ 提交人 CHECK；期初审核（P1-2/P1-4）。
- `fn_contract_receivable(asOf)` / `fn_contract_payable(asOf)` 历史余额；F03–F06 改用函数（P1-9）。
- C09/F09 无节点分支改为直接取 F03/F04，不再虚增逾期（P1-9）。
- 折旧同期间红冲改用部分唯一索引；预算明细/已批准单据 INSERT/UPDATE 守卫；TRUNCATE 保护（P1-5/P1-8）。
- 收入 CONFIRMED 只允许转 VOID；审批态必须携带审核人/时间（P1-5）。
- 资产/预算/往来单位/折旧补 `is_opening`；附件 `content_hash`/`deleted_at`；密码历史表（P1-3/P2）。
- 状态迁移白名单、合同最后一条项目关系保护、分配写入触发器、关系/节点/资本化日检视图（P2）。

**门禁状态（2026-12-01）**：

- 已关闭：`scope` 模块与写守卫（`backend/scope` + `ScopeResolverIT`）；DB 应用角色、审计脱敏、登录限速（V6 + `AuditSanitizer` + `LoginRateLimiter`）；归档/终止写入守卫（V7 + `WriteGuardIT`）；月度日检接入（`DailyCheckService` + `DailyCheckServiceIT`）；用户/角色管理与会话吊销（`system/` + `SessionAdmin` + `UserAdminIT`）；附件（`attachment/` + `AttachmentApiIT`）；项目进度（`ProjectProgressIT`）；schema 在 PostgreSQL 16 执行验证（V1–V7 + smoke + 40 tests）。
- 剩余 P2：期间口径 P02/P03/P09/P11/R01/R03/D07 的指标 Mapper SQL；导入主数据撤销的专用删除路径；成本/资金/研发/资产/经营分析页面（M1 前端已覆盖登录、项目、合同、附件、用户与角色）。

### v1.3 最终门禁（2026-12-01）

最终门禁捕获并修复：

- **P1-9**：`fn_contract_receivable/payable` 接受“当前 VOID 但 `voided_at` 晚于 asOf”的记录，历史余额不再漏计。
- **P1-7**：新增 `trg_cost_capitalized_duplicate` 与 `v_capitalized_duplicate_expense_check`；采购合同形成资产后，新增非资本化采购成本被阻断（红冲、历史成本、既有记录编辑不受影响）；资产侧新增 `trg_asset_capitalized_guard` 反查。
- **SQL 静态门禁**：修复检查视图创建顺序（移到所有表之后）、asOf 包装视图列 typmod（显式 `numeric(18,2)` 转换）、资本化触发器过宽、`budget_item/project_contract_relation/depreciation_allocation/asset_usage/cost_allocation` 的 TRUNCATE 缺口；补齐预算明细 UPDATE 双向检查、项目关联 UPDATE 守卫、导入批次直接 APPROVED 插入拦截、VOID 反向约束、SUBMITTED 字段约束、折旧未分摊唯一索引、合同原额变更守卫、项目级视图时点过滤。

**P1 状态：设计层 P1-1 至 P1-10 全部关闭。** M1 后端链路（登录/权限/会话、用户与角色、项目与进度、合同、往来单位、字典、附件、审计/审批）已完成；剩余为期间指标 Mapper、导入主数据撤销路径，以及成本/资金/研发/资产/经营分析页面。

**数据库与门禁验证（2026-12-01）**：在临时 `postgres:16-alpine` 上，`schema.sql` + `seed.sql` 执行通过；随后拆为 Flyway `V1–V7`，在全新数据库按序执行通过；[smoke.sql](../../db/tests/smoke.sql) 覆盖合同激活、变更/预算/收入审批、结算、成本/收付款、折旧、应收应付、asOf、红冲、禁删/TRUNCATE、资本化重复费用等场景，全部通过。`backend/run-tests.ps1` 在真实 PostgreSQL 上跑 40 个测试，覆盖 scope 矩阵、登录/CSRF/会话与强制下线、用户与角色管理、项目/项目进度/合同/往来单位 API、附件上传下载去重软删、变更审批与自审拒绝、审计脱敏、登录限速、归档/终止写入守卫与日检，全部通过。同日在 `postgres:16-alpine` + 后端 jar + Vite 开发服务器上完成前端端到端验证：登录 → 强制改密 → 新建项目与进度 → 新建客户 → 新建合同 → 关联项目 → 生效 → 录入并提交变更 → 上传附件，页面与接口行为一致。

结论：**可进入 M1 准备；M1 开工前必须完成上述第 1、2、7 项验证。**

## 0. 总结论

**方向成立，但不能按当前基线直接进入开发。** 模块化单体、单一指标口径层、成本与付款分离、补充协议即变更、显式审计与导入隔离这些主决策经得起评审；问题集中在“设计写了、schema/API 没接住”和“权限只覆盖列表/详情，没有覆盖所有读取出口”。

合并去重后：

| 级别 | 数量 | 含义 |
|---|---|---|
| P1 | 10 组 | 会导致数据错误、安全越权、指标失真或 M3 无法交付，必须先修 |
| P2 | 13 组 | 上线前应修，或必须取得业务/PRD 追认 |
| P3 | 6 组 | 文档一致性、展示、可维护性改进 |

评审同时否定了 3 条“看似严重但不成立”的结论，见 §4。

## 1. P1 阻断项

### P1-1 数据范围没有贯穿所有读取出口，指标缓存还会跨用户串数据

**来源**：架构 P1-1/P1-3、PRD 覆盖 P1-1、指标报告（隐含）。

**证据**：
- [01 §6.1](01-architecture.md) 只承诺“所有列表查询与详情校验”调用 DataScope；[03 §9](03-metric-dictionary.md) 的指标聚合与缓存键是“指标 + 参数 + 数据版本号”，不含用户或范围。
- [04 §11](04-api.md) 的 `/dashboard/*` 只要求 `dashboard.view`，`/reports/*` 只要求 `report.view`；`/dashboard/metrics/{code}/drilldown` 直接返回成本/资金明细。
- `/graph/*`、`*/export`、`/attachments/{id}/download` 只校验模块动作权限，没有对象级范围；附件 `biz_type` 没有闭合枚举与“类型 → 模块 → 权限 → 范围”映射。
- PRD 3.2 中项目经理、商务、研发的驾驶舱是“授权范围”，但设计没有按模块生成范围的机制。

**影响**：项目经理/商务/研发可在驾驶舱看到部门全量收入、成本、利润；管理员先查全量后，60 秒内其他用户会命中同一缓存；下钻、图谱、导出、附件可绕过 `cost.view`/`fund.view` 或对象范围。

**修正**：
1. `MetricService` 显式接收 `DataScope` 并下推到聚合 SQL；部门总额只对 `ALL` 角色开放。
2. 缓存键加入“范围指纹”（排序后的项目/合同 ID 集哈希），禁止裸指标缓存。
3. 建立 `(role, module) → scope` 解析表，替代单一 DataScope；补齐 PRD 3.2 的模块级差异。
4. 所有读取出口统一走 `DataScopeGuard`：下钻同时校验底层模块 view 权限；图谱逐节点过滤；导出要求 view + export；附件按 `biz_type` 注册表解析；越权一律 404。
5. 增加“同指标、不同范围用户、60 秒内先后请求”的集成测试，以及“越权详情/列表/导出/图谱/下载均 404”的矩阵测试。

### P1-2 导入与批次撤销绕过数据范围，期初导入绕过单级审核

**来源**：架构 P1-2。

**证据**：[04 §12](04-api.md) 的导入/撤销只要求 `import.execute`/`import.revoke`；校验项不含“录入人是否有权访问该行项目/合同”；批次列表、详情、`raw_data` 没有创建人或范围过滤。迁移计划要求导入“当前批准预算”和 `is_opening=true` 的已确认收入，但导入路径没有 `approved_by`/`confirmed_by` 的赋值与审核规则。

**影响**：有导入权限的人可把成本、收入、流水写入无权项目；可查看/撤销他人批次；ADR-0011 的“审核人 ≠ 提交人”在期初数据上被绕过且无痕迹。

**修正**：逐行解析 `project_id`/`contract_id` 并调用 DataScope，越界行失败；批次列表/详情/撤销按创建人 + 范围过滤；导入预算/收入只能写 DRAFT，或引入“批次级审核”并落 `submitted_by/approved_by/审核时间/代审关系`；批次与行写入落审计。

### P1-3 会话吊销、权限缓存失效与密码/会话策略缺失

**来源**：架构 P1-4。

**证据**：[01](01-architecture.md) 只有“Session 30 分钟无操作失效”，`/users/{id}` 支持停用/重置密码，但全文没有会话注册表、强制下线、权限缓存失效、失败锁定、Session ID 轮换、Cookie `Secure/SameSite`、强制改密全局过滤器。

**影响**：停用/降权/改密后旧 Session 仍可用；权限缓存不失效使降权在缓存周期内无效；无锁定可被暴力破解；存在会话固定风险；强制改密可能被某个控制器绕过。

**修正**：增加用户级 `auth_version` 或 Redis 会话索引，停用/改密/改角色时递增并清除该用户全部 Session 与权限缓存；限制并发会话、登录后轮换 Session ID；补密码复杂度/历史、失败锁定与限速；Cookie 设 `HttpOnly + Secure + SameSite=Lax`；全局 Filter 强制改密，只放行认证相关端点；登录失败/登出落审计。

### P1-4 审计的机密性、覆盖面与不可变性不足

**来源**：架构 P1-5、数据库 P3。

**证据**：[01 §6.3](01-architecture.md) 的 AOP 保存“字段级前后值”，没有字段白名单/脱敏；`audit_log` 查询只要求 `audit.view`，没有范围；不可变触发器只覆盖 `UPDATE/DELETE` 行级操作，`TRUNCATE` 不触发；三张审核表没有数据库级“审核人 ≠ 提交人”约束；导入撤销、附件物理删除是否逐对象审计未定义。

**影响**：更新用户时可能把 `password_hash`、手机号、邮箱写入审计并被有 `audit.view` 的人或备份带出；表 owner 可 `TRUNCATE audit_log`；审核人可以等于提交人；批次撤销可能没有逐对象前后值。

**修正**：为每类实体定义审计投影/脱敏白名单（永不落密码哈希、令牌；PII 脱敏）；审计表使用独立数据库角色，仅 INSERT/SELECT，撤销 UPDATE/DELETE/TRUNCATE，并加 TRUNCATE 事件触发器；三张审核表加 `CHECK (status NOT IN ('APPROVED','CONFIRMED') OR approved_by <> submitted_by)`；导入/撤销生成“批次级 + 逐对象”审计；越权/404/登录失败也入审计。

### P1-5 单级审核状态机与 schema 不一致，已生效单据可改可删

**来源**：领域 P1-2、架构 P1-6、数据库 P2-2、PRD 覆盖（审批记录）。

**证据**：
- [02 §3.3](02-domain-model.md) 规定三类单据共用 `DRAFT → SUBMITTED → APPROVED/REJECTED → DRAFT`，但 `budget_version.status` 的 CHECK 只有 `DRAFT/SUBMITTED/APPROVED/SUPERSEDED`，没有 `REJECTED`；三张表都没有 `reject_reason/rejected_by/rejected_at`。
- 已 APPROVED 的 `contract_change.change_amount`、`budget_version.total_amount`、CONFIRMED 的 `revenue_record.amount` 可被 UPDATE；财务台账可被 DELETE；归档项目/终止合同仍可写入。
- schema 没有 PRD 6.1 列出的“审批记录”实体。

**影响**：预算驳回写 `REJECTED` 会违反 CHECK（500 或丢失语义）；驳回原因无处存；已生效金额可被事后改写；删除一条变更会让合同有效金额从 120 回到 100；删除成本/回款会直接改变利润与应收；审批历史只能靠审计日志，而 ADR-0009 明确审计不用于重建业务状态。

**修正**：`budget_version.status` 增加 `REJECTED`；三张表补驳回字段；增加 `approval_record`（单据类型/ID、动作、操作人、时间、原因、快照）；对 APPROVED/CONFIRMED 行加不可变触发器，对已生效财务台账禁删（导入批次撤销走显式例外）；补状态迁移守卫与 `version` 乐观锁；数据库约束 `approved_by <> submitted_by`。

### P1-6 合同甲乙方建模错误：部门无法作为合同一方

**来源**：领域 P1-1、数据库 P2-10。

**证据**：`contract.party_a_id`、`party_b_id` 均 `NOT NULL` 且必须不同，且都指向 `counterparty`；但 [ADR-0012](../../docs/adr/0012-unified-counterparty-master-data.md) 与领域 §2.8 明确“部门自身不作为往来单位记录”。PRD 6.5 只列 `customer_id`、`supplier_id`。

**影响**：一张只有客户的承揽合同，第二方没有合法值；只能把部门伪装成往来单位或虚构第二方，污染客户/供应商报表与图谱。外委/采购合同同理。

**修正**：合同改为可空的 `customer_id` / `supplier_id`，按 `contract_type/contract_direction` 校验“恰有一个外部主体”；或增加内部主体标识。同步修改 ADR-0012、领域模型、图谱节点与往来单位统计口径。

### P1-7 BR-09 资本化与费用化的边界没有落地

**来源**：领域 P1-3、PRD 覆盖 P2-8。

**证据**：领域 §2.7 写“采购合同经项目-合同关联进入成本”，但 PRD 4.3/5.7 与 BR-09 要求“形成固定资产的采购不得全部计入当期项目成本”。schema 没有 `is_capitalized`/`asset_id`/`exclude_from_cost` 等标记；同一采购合同可同时产生项目 `cost_record`、资产原值与折旧分摊；折旧又可能再生成“资产折旧”成本。

**影响**：部门利润可能同时扣购置成本和折旧（重复），或者资本项目投资完全不进成本（漏计）；BR-09/BR-14 在数据库层无法保证。

**修正**：明确“资本化购置”与“费用化成本”的判定与落库方式（建议成本记录增加 `is_capitalized` 或 `asset_id`，或单独资本化表）；规定资本项目成本是否进入部门经营利润；对“资产形成后同一采购合同不得再计费用化成本”加校验；指标层显式排除资本化金额。

### P1-8 退款/红冲无法表达，应收应付视图方向性算错

**来源**：数据库 P1-3、领域 P2-11。

**证据**：`cost_record/revenue_record/cash_record.amount` 都是 `> 0`；`cash_record` 没有 `reversal_of_id`；`v_contract_receivable` 把所有 `direction='IN'` 的合同流水当回款，`v_contract_payable` 只统计 `OUT`。GLOSSARY/领域却要求“红冲＝反向记录”。

**影响**：采购付款 100 后供应商退款 100，只能记 `IN 100`：应付视图仍显示 `paid=100`、`prepaid=100`，应收视图同时报 `advance=100`；销售多收退款同理。用 VOID + 重录则丢失退款事件。红冲无法追溯到原流水。

**修正**：允许带符号金额或增加冲销对（`reversal_of_id`），视图按净额汇总；或明确“红冲 = VOID + 重录”并从文档删除“反向记录”表述；`revenue_record` 的 `confirmation_status` 与 `status` 两个维度需统一优先级，避免 CONFIRMED + VOID 并存。

### P1-9 核心指标口径未闭合（7 项）

**来源**：指标评审。

| 指标 | 问题 | 修正 |
|---|---|---|
| C08/C09 到期/逾期应收 | 计划层节点金额直接当会计应收；C09 可大于 F03 应收余额；无 COLLECTION 节点时把全部未收判逾期；未过滤合同状态 | C08 明确为计划层；另设会计层逾期 `max(0, min(节点到期额, 已确认应收) − 回款)`；无节点按合同到期日/账龄判断；过滤有效 SALES 合同；下钻补虚拟行 |
| F07 回款率 | 分母“期间到期”未定义，C08 是“截至日累计”；分子含预收/期初 | 分母 = 期初逾期未收 + 本期新增到期；分子排除期初与预收，或提供双口径并标注 |
| F09 逾期应付 | 复用 C08 的“无节点回退已确认收入”，外委/采购无收入则为 0 | 独立定义：PAYMENT 节点到期额 − 合同累计付款；无节点回退到 `max(0, 关联成本 − 付款)`（即 F04） |
| F10 资金缺口 | “应付余额(项目)”在 schema/字典中没有定义；不含未来回款；P13 抹掉预收 | 新增 `v_project_payable` 与付款项目归属规则；缺口 = 剩余成本 + 项目应付 − 项目应收 − 预计未来回款；或改名为“未覆盖成本”并明确不含预收 |
| P07 已承诺 | 只填比例时无金额；合同变更后不重算；无法按预算成本类别归集 | 分配额 = `coalesce(allocated_amount, ratio × current_amount)`；变更审批后重校验；按 `relation_type` 映射外委/采购类别，其余类别为 0 并标注 |
| D01 部门利润 | 只统计 `cost_record`，折旧在 `depreciation_record`，且 PRD 的“其他应计期间费用”没有载体 | 确定折旧唯一载体（建议 `depreciation_record` 为源，指标层计入项目/部门）；明确一期是否含“其他应计期间费用”，不含则标注为对 PRD 7.4 的有意偏离 |
| 期初/时点 | F03–F06 是当前余额视图，无 `as_of`；期初记录参与期间趋势 | 期间类默认排除 `is_opening`，余额类包含；增加 `as_of` 参数或明确只支持当前时点并标注“数据截至” |

**另需补**：C06“已结算金额”目前是收入/成本替代口径，PRD 要求结算记录；P13 项目应收依赖 `cash_record.project_id`，多项目合同会漏计；P10 最新预计收入为 NULL 时的回退未定义；A01/A03/A06 缺处置日期、入账日期与分摊金额。详见 §3。

### P1-10 研发/资本一期模型缺失，M3 无法按 PRD 交付

**来源**：架构 P1-6、PRD 覆盖 P2-5/6/7、领域 P2-9。

**证据**：PRD 5.6 要求研发方向、技术目标、技术路线、技术成熟度等；5.7 要求投资类别、投资效益；12.1 明确“研发和资本数据模型应在第一期确定”。但 `project` 只有通用字段，没有 `rd_project_profile` 或资本投资扩展；`04` 没有对应 API；`05` 研发详情也只列了部分属性。研发任务/研发人员在 8.9 有要求，设计未声明由 PMS 承接或提供最小模型。

**影响**：M3 的研发/资本演示无法实现；后期补字段需要迁移；UAT-16/18/19 只能覆盖基础台账。

**修正**：新增 `rd_project_profile`（1:1）与资本投资扩展（投资类别、效益测算）；补 API/表单/详情标签；明确研发任务/人员由 PMS 深链还是本系统最小任务表；更新 M3 范围与 UAT。

## 2. P2：上线前应修或需业务追认

| 编号 | 问题 | 主要修正 |
|---|---|---|
| P2-1 | 模块依赖规则不可执行：graph 需要 counterparty/rd，common 承载 DataScope 需查业务表，attachment 反查业务对象形成环，project/contract 互相暴露端点 | 抽出 `scope` 模块/读端口；用“允许依赖方向矩阵”替换五条口述规则；概览/分析路由移到 metric/report；ArchUnit 守护 |
| P2-2 | 项目/合同/资产生命周期元数据与状态迁移防线缺失：无 `archived_at/by/reason`、`terminated_at/by/reason`、处置信息；`TERMINATED → ACTIVE` 可直接 UPDATE；ACTIVE 前置条件无约束 | 补元数据字段、状态迁移白名单触发器/服务；归档/终止/处置写入审计；对归档后收付款定义例外 |
| P2-3 | 跨聚合一致性只做单列外键：cost/revenue 的 project+contract 组合不校验；cash.milestone 与 contract 不校验；折旧分摊项目不校验资产使用 | 组合外键/触发器指向 `project_contract_relation`；校验节点归属合同；校验资产-项目使用关系；删除关联前检查下游 |
| P2-4 | 合计类不变量只靠服务：预算明细、成本分摊子记录、折旧分摊、资产使用比例；作废一条分摊子记录会让合计小于头金额 | 增加校验视图/延迟约束触发器；`cost_allocation` 增加状态与整头重分摊；禁止物理删除；月度日检 |
| P2-5 | 合同变更金额一致性：`after_amount = before_amount + change_amount` 无约束；有效金额无下限；变更审批后不重校验分配 | 加 CHECK 或删除 before/after 只信 change_amount；`current_amount >= 0`；审批事务内锁合同并重校验分配合计 |
| P2-6 | 编号并发与导入外部编号冲突；编号长度可超字段；Flyway 事务边界；identity 导入 | 提供原子 `next_number` 函数；导入外部编号回写高水位；长度校验；拆分 Flyway 时移除 schema/seed 的 BEGIN/COMMIT；导入后重置 identity |
| P2-7 | 项目成员/项目关系无页面入口，数据范围无法配置；项目进度无来源；研发任务/人员无落点 | 项目详情增加“成员与关系”标签；项目进度明确 PMS 深链或本系统字段；研发详情增加任务/人员入口 |
| P2-8 | PRD 字段缺口：合同结算记录、成本付款状态/按分类已付款、资本投资类别/效益、研发专属属性、资产折旧方法/使用部门展示 | 需业务拍板：补实体或正式修改 PRD；见 §5 |
| P2-9 | 折旧唯一载体未定；折旧分摊是否生成成本记录未定义；D01/P02 与 A03/A04 可能双算 | 见 §5 决策；指标层与视图统一 |
| P2-10 | 驾驶舱缺筛选参数、导出端点、项目排行、近期事项、资本投入结构；图谱缺研发项目节点、项目筛选、连线点击 | 04 补 `/dashboard/summary` 参数与 `/dashboard/export`；03 补资本投入结构；04/05 补图谱参数与交互 |
| P2-11 | 导入生命周期不完整：下游引用只列 4 类；撤销是否单事务未说明；并发 confirm 无 CAS；原文件未存储；合同变更无导入模板 | 全量引用预检 + 单事务撤销；`UPDATE ... WHERE status='VALIDATED'` CAS；`import_batch` 存原文件/hash；补变更导入 |
| P2-12 | 并发/幂等/性能/备份/上传安全：缺 version 字段、审核非原子、锁顺序未定、全局缓存版本、缺部分索引、备份与附件不一致、上传仅扩展名白名单 | 补 version/CAS/锁顺序；按域失效缓存 + single-flight；部分索引；备份切点与 hash 校验；magic bytes/文件名清洗/下载头/排序列白名单 |
| P2-13 | 期初/时点与资产口径：视图不输出 `is_opening`；`asset.book_value` 语义不明；缺处置字段/折旧作废；字典字段无外键；无币种扩展位 | 视图补 `is_opening`；明确 `original_value/capitalized_value/净值`；补处置/折旧作废；字典校验或 FK；金额表加 `currency_code` 或明确单币种 |

## 3. P3 与文档一致性

1. **分配口径**：GLOSSARY 说“金额与比例二选一”，领域说“金额优先”，schema 允许两者并存；统一为“金额优先 + `allocation_basis`”或严格二选一。
2. **项目成员角色**：GLOSSARY/ADR 写“负责人/成员/观察者”，schema 只有 `MEMBER/OBSERVER`，领域又说负责人由 `manager_id` 表达；三处统一。
3. **“授权范围”语义**：GLOSSARY 改为“关系推导”，PRD 3.2 仍写“授权”；需 PRD 追认或明确“授权＝角色授予 + 关系推导”。
4. **UAT 映射**：UAT-02 在 M2 验收“完整经营信息”，但研发/资产标签 M3 才交付；M1 的权限矩阵退出标准没有对应 UAT。
5. **一期新增项**：期初快照、单级审核、预收预付、资产处置不在 PRD 原文，需 ADR/PRD 变更说明并定义验收口径。
6. **配置化与多币种**：PRD 11.3/9.1 要求类型可配置、多币种预留；ADR-0010 已固定顶层类型、schema 无币种字段，需 PRD 追认或补 `currency_code`。

## 4. 已否定或降级的结论（避免误修）

| 报告结论 | 核验结果 | 处理 |
|---|---|---|
| “资产台账缺折旧方法/使用部门” | `asset.depreciation_method`、`asset.department_id` 实际存在；缺的是页面列与领域文档展示 | 降为 P3 展示缺口，不改表 |
| “seed 没有 role_permission，系统零权限” | 设计明确“角色权限映射由初始化服务按 PRD 3.2 写入”，不是 seed 缺陷；但初始化服务未定义 | 降为 P3，补初始化服务说明与权限点目录 |
| “schema.sql 自带 BEGIN/COMMIT 是 P1” | 该文件是 psql 基线；只有原样塞进 Flyway 才会破坏事务 | 降为 P2 迁移注意事项，拆 Flyway 时移除 |
| “模块依赖规则是 P1” | 不构成数据/安全风险，但按现规则 ArchUnit 无法通过 | 降为 P2 首位，实施前重写规则 |
| “成本记录去掉付款状态” | 是 ADR-0004 的有意偏离，不是缺陷；但 PRD 5.4 字段与“按分类已付款金额”需要业务追认 | 保留为 §5 决策项 |
| “合同结算记录缺失” | 是设计的有意派生口径，不是实现遗漏；但与 PRD 5.3/8.5 的“结算记录”不一致 | 保留为 §5 决策项 |

## 5. 需要拍板的 6 个问题

| # | 问题 | 建议 |
|---|---|---|
| D1 | 合同主体如何表达 | 改为可空 `customer_id`/`supplier_id`，按方向校验“恰有一个外部主体”；同步 ADR-0012。不建议把部门伪装成往来单位 |
| D2 | 合同结算记录 | 增加轻量 `contract_settlement`（合同、日期、金额、类型、依据、附件）；C06/C07 改按结算额，保留收入/成本作为明细。若不做，必须修改 PRD 5.3/8.5 并标注“派生口径” |
| D3 | 成本付款状态与“按分类已付款” | 建议维持 ADR-0004（付款只在合同/项目层），并取得 PRD 删除该字段的追认；若业务坚持逐条状态，再给 `cash_record` 增加可选 `cost_id` 并派生 |
| D4 | 折旧唯一载体 | 建议 `depreciation_record` 为唯一源，指标层把分摊折旧计入 P02/D01；不生成 `cost_record`，避免双算；A03 净值和 P02 共用分摊明细 |
| D5 | “已承诺金额”口径 | 建议 = 合同有效金额 − 已发生成本；按 `relation_type` 只映射外委/采购类别，其余类别为 0 并在 UI 标注；变更审批后重算 |
| D6 | 审批历史 | 建议新增 `approval_record`（单据类型/ID、动作、人、时间、原因、快照），状态字段只存当前态；满足 PRD 6.1 的“审批记录”实体 |

## 6. 修订顺序（建议）

1. **决策**：先定 §5 的 D1–D6，避免改两遍。
2. **领域与 schema**：P1-5/6/7/8、P2-2/3/4/5、Flyway 拆分；同步 ADR 与 GLOSSARY。
3. **指标重写**：P1-9、P2-9/13；新增项目应付视图、折旧口径、期初/时点规则；逐指标写下钻对账。
4. **权限与安全**：P1-1/2/3/4；DataScope 贯穿指标/缓存/图谱/导出/附件；会话吊销；审计脱敏；导入审核。
5. **交付补齐**：P1-10、P2-7/8/10/11；研发/资本模型、结算、驾驶舱、图谱、UI 标签。
6. **定向复审**：只复审改过的文档与 schema，重点 3 个维度（领域/schema、指标、权限安全），P1 清零后再开 M1。

预计文档与 schema 修订 3–5 个工作日（不含实现），定向复审 0.5–1 天。

## 7. 评审边界

未覆盖：应用代码（尚不存在）、真实数据下的执行计划与并发压测、法务/税务合规、具体基础设施选型。指标与视图结论基于 schema 静态推理与少量 PostgreSQL 冒烟数据，正式实现后需用 10 万条种子数据复测。
