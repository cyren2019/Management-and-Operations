# 领域模型设计（v1.1）

> v1.1 依据 [多智能体评审报告](07-review-report.md) 修订。术语以 [GLOSSARY.md](../../GLOSSARY.md) 为准；取舍见 [ADR 0001–0018](../../docs/adr/README.md)；表结构见 [db/schema.sql](../../db/schema.sql)。

## 1. 领域全景

| 上下文 | 职责 | 核心聚合 |
|---|---|---|
| 项目 | 项目台账、成员、关系、进度、预计成本、研发/资本档案 | Project |
| 合同 | 合同、变更、合同关联、履约节点、结算、图谱 | Contract / ContractSettlement |
| 预算 | 项目预算版本与明细 | BudgetVersion |
| 成本 | 成本记录、资本化标记、跨项目分摊、红冲 | CostRecord / CostAllocation |
| 资金 | 收入确认、收付款流水、应收应付 | RevenueRecord / CashRecord |
| 研发与资产 | 研发成果与应用、资产与折旧 | RDDeliverable / Asset |
| 平台 | 账号权限、数据范围、审批、往来单位、字典、编号、附件、导入、审计、指标 | 各支撑实体 |

```mermaid
erDiagram
    DEPARTMENT ||--o{ PROJECT : owns
    APP_USER ||--o{ PROJECT : manages
    PROJECT ||--o{ PROJECT_MEMBER : has
    PROJECT ||--o{ PROJECT_RELATION : relates
    PROJECT ||--o{ PROJECT_PROGRESS : progress
    PROJECT ||--o| RD_PROJECT_PROFILE : rd_profile
    PROJECT ||--o| CAPITAL_PROJECT_PROFILE : capital_profile

    COUNTERPARTY ||--o{ PROJECT : customer
    COUNTERPARTY ||--o{ CONTRACT : customer
    COUNTERPARTY ||--o{ CONTRACT : supplier

    CONTRACT ||--o{ PROJECT_CONTRACT_RELATION : linked
    PROJECT ||--o{ PROJECT_CONTRACT_RELATION : linked
    CONTRACT ||--o{ CONTRACT_CHANGE : changes
    CONTRACT ||--o{ CONTRACT_MILESTONE : milestones
    CONTRACT ||--o{ CONTRACT_SETTLEMENT : settlements
    CONTRACT ||--o{ CONTRACT_RELATION : related

    PROJECT ||--o{ BUDGET_VERSION : budgets
    BUDGET_VERSION ||--o{ BUDGET_ITEM : items

    PROJECT ||--o{ COST_RECORD : costs
    CONTRACT ||--o{ COST_RECORD : costs
    COST_ALLOCATION ||--o{ COST_RECORD : children

    PROJECT ||--o{ REVENUE_RECORD : revenues
    CONTRACT ||--o{ REVENUE_RECORD : revenues
    CONTRACT ||--o{ CASH_RECORD : cash
    PROJECT ||--o{ CASH_RECORD : cash

    PROJECT ||--o{ LABOR_HOUR : hours
    PROJECT ||--o{ RD_DELIVERABLE : produces
    RD_DELIVERABLE ||--o{ RD_DELIVERABLE_APPLICATION : applied
    PROJECT ||--o{ RD_DELIVERABLE_APPLICATION : applies

    PROJECT ||--o{ ASSET : capital_project
    ASSET ||--o{ ASSET_USAGE : used_by
    PROJECT ||--o{ ASSET_USAGE : uses
    ASSET ||--o{ DEPRECIATION_RECORD : depreciates
    DEPRECIATION_RECORD ||--o{ DEPRECIATION_ALLOCATION : allocated

    DEPARTMENT ||--o{ ANNUAL_TARGET : targets
```

## 2. 聚合与不变量

### 2.1 Project（项目）

- 四类固定：`SALES` 承揽、`RD` 研发、`CAPITAL` 资本、`INTERNAL` 内部专项（ADR-0010）。
- `project_type` 进入 `ACTIVE` 后不可修改。
- 负责人 `manager_id` 必填；项目成员只表达成员/观察者，负责人不重复入成员表。
- 状态变更与归档元数据：`archived_at/by/reason`；归档后业务写入拒绝，解除归档需 `force.status_change` 并审计。
- 项目进度按期间记录（`project_progress`），取最新期间展示；一期由项目经理手工更新，PMS 只做深链。
- 研发项目扩展档案 `rd_project_profile`：研发方向、技术目标、技术路线、技术成熟度、研发周期、研发负责人。
- 资本项目扩展档案 `capital_project_profile`：投资类别、投资计划、效益说明、完成度。
- 预算金额不存项目主表，取当前已批准预算版本。
- 预计剩余成本与预计总收入按 `project_forecast` 期间记录，取最新一期非空值。

### 2.2 Contract（合同）

- 四类固定：`SALES` 承揽（收入）、`OUTSOURCE` 外委（支出）、`PURCHASE` 采购（支出）、`OTHER` 其他。
- **合同主体**：`customer_id` 与 `supplier_id` 恰有一个非空。收入合同挂客户、支出合同挂供应商；部门自身不作为往来单位（D1，ADR-0012 修订）。
- **当前有效金额 = 原始金额 + 所有 APPROVED 变更金额**，不落库、不手工改（ADR-0005）。
- **承揽合同**进入 `ACTIVE` 必须至少关联一个项目（数据库触发器 + 服务校验）；**外委合同**不强制关联项目（ADR-0023）；采购与其他合同仍须关联；`DRAFT` 可暂不关联。
- 同一合同与同一项目只有一条关联；关联必须带分配金额或比例；单项目默认 100%。
- 分配约束：金额优先，比例按当前金额折算；合计不得超过当前有效金额；变更审批后重校验。
- **结算记录** `contract_settlement`：合同级、有日期/金额/阶段/依据/附件，ACTIVE/VOID；已结算金额按 ACTIVE 结算记录合计（D2）。
- 合同变更只在 `ACTIVE/SUSPENDED/COMPLETED` 允许；APPROVED 后不可改、不可删；驳回可回 DRAFT。
- 补充协议：金额/条款变化走 `contract_change`；仅引入新的独立交易时才建独立合同并关联（ADR-0005）。
- **合同关联**：`contract_relation` 记录合同之间的多对多关系；本期只开放外委合同（`OUTSOURCE`）→ 承揽合同（`SALES`），关系类型 `OUTSOURCE_OF`，同一对合同同一类型只有一条记录（ADR-0021）。
- 新建外委合同必须至少关联一份承揽合同；每条关联必须带**外委分配金额或比例**（金额优先，比例按外委合同当前有效金额折算），同一外委合同的分配合计 ≤ 当前有效金额；合同金额变更审批时重校验，超额阻断。
- 合同关联可在非终止状态增删改，记审计；`TERMINATED` 的承揽合同不可新增关联，已有关系保留。外委合同可以没有项目，因此不再检查"外委与承揽是否有共同项目"（ADR-0023）。
- 合同关联只表达来源与分配，不进入收入/成本指标；实际外委成本仍由项目-合同分配与成本记录表达。
- `contract_relation` 的 `SUPPLEMENT_OF/RELATED` 类型保留给补充协议/其他关联，本期不开放录入。
- 终止：`TERMINATED` 终态，必须填写 `terminate_reason`；`terminated_at/by` 记录。

### 2.3 审批（Approval）

- 三类单据共用单级审核：`DRAFT → SUBMITTED → APPROVED/REJECTED`，REJECTED 可回 DRAFT。
- `approval_record` 只追加记录每次提交/审核/驳回/作废（单据类型、ID、动作、人、时间、原因、快照）。
- 审核人不得为提交人：数据库 CHECK + 服务校验；已批准记录金额/条款冻结。
- 预算版本批准时，旧 APPROVED 自动转 SUPERSEDED；同一项目同时只有一个 APPROVED（部分唯一索引）。
- 收入确认 CONFIRMED 后不可改金额；作废通过 `status=VOID` + `voided_*`，保留原记录。
- 期初导入的预算/收入必须经过批次级审核，补 `approved_by/confirmed_by`（ADR-0008 修订）。

### 2.4 Budget（预算）

- 一个项目多个版本；状态 `DRAFT/SUBMITTED/APPROVED/REJECTED/SUPERSEDED`。
- 同一时点只允许一个 APPROVED；批准新版本时旧版本转 SUPERSEDED。
- 已批准版本不可编辑；调整 = 新建 ADJUSTMENT 版本。
- `total_amount` 必须等于明细合计（服务校验 + `v_budget_item_check` 日检）。
- 预算执行率分母 = 当前批准版本总额；无批准版本返回 null。

### 2.5 Cost（成本）

- 成本只表达发生，不保存付款状态（ADR-0004）；付款在合同/项目层统计。
- `project_id` 为空 = 部门公共费用；只进部门报表。
- 若同时有项目和合同，合同必须经 `project_contract_relation` 关联到该项目（服务校验 + 日检）。
- 金额允许负数表示红冲；负数必须带 `reversal_of_id` 或 `void_reason`（数据库 CHECK）。
- 作废：`status=VOID` + `voided_at/by/reason`；作废后不可再改；禁止物理删除。
- 跨项目分摊：`cost_allocation` 保留原始金额与规则，子记录逐项目挂账；`Σ ACTIVE 子金额 = 原始金额`，作废子记录必须整头重分摊。
- **资本化**：`is_capitalized=true` 的采购成本计入资本投入，不计入项目实际成本与部门经营利润；可关联 `asset_id`；资产形成后同一采购不得再计费用化成本（ADR-0015）。

### 2.6 Fund（收入与资金）

- 收入确认必须同时关联项目和合同，且合同关联该项目；确认后才计入应收与收入指标。
- 收入确认走单级审核；CONFIRMED 后不可改金额；作废走 `status=VOID`。
- 资金流水只记录实际发生；计划在履约节点；实际收付款永不回写节点。
- 金额允许负数：退款/红冲用负数记录，方向保持原经济方向（例如付款退款 = OUT 负数），视图按净额汇总。
- 应收余额（合同级）= `max(已确认收入 − 合同回款, 0)`；预收 = 反向差额；负数红冲参与净额。
- 应付余额（合同级）= `max(关联成本 − 合同付款, 0)`；预付 = 反向差额。
- **外委付款上限**：外委合同累计 ACTIVE OUT 付款净额（含期初，红冲参与，作废排除）不得超过合同有效金额；新增/上调付款、变更减额、下调原额均阻断（ADR-0024）。
- 回款/付款可关联履约节点与项目；多项目合同的收付款必须带 `project_id`，否则不进入项目级应收应付并产生数据质量警告。
- 期初：`is_opening=true` 参与余额与累计，默认排除期间趋势；视图输出 `opening_*` 列。
- 余额指标支持 `asOf`；流量指标按业务日期。

### 2.7 R&D（研发）

- 研发项目复用 `project`，`project_type=RD`；扩展属性在 `rd_project_profile`。
- 研发任务属于执行域：一期通过 PMS 深链承接；本系统不建任务表；研发人员通过项目成员与工时体现。
- 研发成果必须属于一个研发项目；一个成果可应用到多个项目。
- 成果应用率 = 已应用成果数 / 已完成成果数；已完成为 0 返回 null。
- 工时记录人员/项目/日期/小时；人工成本由财务录入或导入；系统只用“工时 × 费率”测算，不自动生成成本（ADR-0014）。
- 研发成本不向承揽项目分摊（一期）。

### 2.8 Asset（资本与资产）

- 资本项目复用 `project`，`project_type=CAPITAL`；扩展属性在 `capital_project_profile`。
- 资产字段：原值 `original_value`、入账价值 `capitalized_value`、购置日期、折旧方法、使用部门、责任人、使用状态、处置日期/金额、来源合同/资本项目。
- **资产净值 = 原值 − ACTIVE 折旧合计**；`capitalized_value` 不等于净值。
- 资产可被多个项目使用（`asset_usage`），分摊比例合计 ≤ 1。
- 折旧按月手工/导入记录，`depreciation_record` 是唯一源；分摊到项目或留空（公共/未分摊）；`Σ 分摊金额 = 折旧金额`；折旧可作废/红冲。
- 折旧分摊计入项目实际成本与部门经营利润；**不生成成本记录**，避免双算（ADR-0016）。
- 资产处置后 `DISPOSED` 终态，必须有 `disposal_date`；不再计提折旧。

### 2.9 往来单位（Counterparty）

- 客户与供应商统一主数据，`is_customer/is_supplier` 标记角色（ADR-0012）。
- 合同按方向引用客户或供应商；部门不作为往来单位。
- 停用后不可用于新合同，历史合同仍可展示。

### 2.10 年度经营目标

- 每部门每年一条：新签合同额、收入、利润、回款目标；修改留审计。
- 目标达成率的分母；历史年度只读。

## 3. 状态机

### 3.1 项目状态

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> ACTIVE: 立项
    PENDING --> ARCHIVED: 取消立项（强制）
    ACTIVE --> SUSPENDED: 暂停
    SUSPENDED --> ACTIVE: 恢复
    ACTIVE --> COMPLETED: 完成
    SUSPENDED --> COMPLETED: 完成
    COMPLETED --> ARCHIVED: 归档
    ARCHIVED --> COMPLETED: 解除归档（强制）
```

进入 `ACTIVE`：负责人、计划起止日期、来源必填；承揽项目无承揽合同时持续警告（不阻断）。

### 3.2 合同状态

```mermaid
stateDiagram-v2
    [*] --> DRAFT
    DRAFT --> ACTIVE: 登记生效（至少一个项目）
    DRAFT --> TERMINATED: 作废
    ACTIVE --> SUSPENDED: 暂停
    SUSPENDED --> ACTIVE: 恢复
    ACTIVE --> COMPLETED: 完成
    SUSPENDED --> COMPLETED: 完成
    ACTIVE --> TERMINATED: 终止
    SUSPENDED --> TERMINATED: 终止
    COMPLETED --> TERMINATED: 终止（强制）
```

- TERMINATED 终态，必须填原因；COMPLETED 后仍可录入补充协议变更，不可新增履约节点。
- 合同登记本身不设审核（ADR-0011）。
- **合同关联项目（ADR-0023）**：承揽合同进入 `ACTIVE` 必须至少关联一个项目，且生效后不能移除最后一个项目；外委合同不强制关联项目；采购与其他合同维持强制关联。

### 3.3 三类单据

```mermaid
stateDiagram-v2
    [*] --> DRAFT
    DRAFT --> SUBMITTED: 提交
    SUBMITTED --> APPROVED: 审核通过（收入为 CONFIRMED）
    SUBMITTED --> REJECTED: 驳回
    REJECTED --> DRAFT: 修改后重提
    APPROVED --> [*]
```

- 预算版本允许 `APPROVED → SUPERSEDED`；收入确认允许 `CONFIRMED → VOID`（保留记录）；合同变更 APPROVED 后不可变。

### 3.4 结算与资产

- 结算：`ACTIVE → VOID`；负数为红冲。
- 资产：`IDLE ↔ IN_USE`，任一状态 → `DISPOSED`（终态）。

## 4. 业务规则落地（BR-01 ~ BR-16）

| 规则 | 落地方式 |
|---|---|
| BR-01 项目编号唯一 | `project.project_code unique` + `next_number` |
| BR-02 合同编号唯一 | `contract.contract_code unique` |
| BR-03 多对多 | `project_contract_relation`（项目-合同）+ `contract_relation`（外委-承揽） |
| BR-04 变更保留历史 | `contract_change` + APPROVED 不可变 + 禁删 |
| BR-05 分配规则 | 金额优先/比例折算；合计校验视图 + 审批触发器 |
| BR-06 合同额/收入/回款分算 | 三张表 + 合同有效金额/应收视图 |
| BR-07 成本/付款分算 | `cost_record` ↔ `cash_record` 分离 |
| BR-08 预算/承诺/实际分算 | 预算版本、合同有效金额、成本/折旧三源 |
| BR-09 资本购置不直接入成本 | `cost_record.is_capitalized` + 指标层排除 + 资产化规则 |
| BR-10 研发独立/关联 | `project_type=RD` + `rd_project_profile` + 成果应用 |
| BR-11 归档不删除 | 状态归档 + 归档元数据 + 禁删/写入守卫 |
| BR-12 修改留前后值 | `audit_log` 字段白名单 + 显式历史表 |
| BR-13 有流水禁删 | `trg_forbid_delete` + 作废/红冲 |
| BR-14 不重复计入 | 分摊头不汇总；资本化成本排除；折旧单一来源 |
| BR-15 可追溯 | 指标层返回来源/下钻；结算/收入/成本明细 |
| BR-16 分摊留痕 | `cost_allocation` + ACTIVE 子合计校验 |

## 5. 关键场景走查

### A. 100 万承揽合同，两个项目 60/40，追加 20 万补充协议

- 合同 `original_amount=100`，关联 P1/P2 分配 60/40；`current_amount=100`。
- 合同转 ACTIVE（触发器校验至少一个项目）；P1/P2 预计收入 60/40。
- 补充协议 +20 走变更；审批后 `current_amount=120`，触发器重校验分配（100 ≤ 120）。
- 结算 60 万、确认收入 60 万、回款 40 万：C06 已结算 60；应收 20。

### B. 外委 30 万，已付 20 万

- 成本 30（合同关联），付款 20（OUT）；应付 10；成本报表 30；现金流 −20。
- 若供应商退款 5 万：记 OUT −5，净付款 15，应付 15；流水与视图同步净额化。

### C. 部门公共费用 5 万

- 成本 `project_id` 为空，类别 OVERHEAD；D01 扣 5 万；项目毛利不受影响。

### D. 10 万共享成本分摊 6/4

- 分摊头 10 万；子记录 P1 6、P2 4；部门合计 10（头不计）；任一子记录作废必须整头重算，否则 `v_cost_allocation_check` 报警。

### E. 研发成果应用于两个承揽项目

- RD1 产生 D1，关联 P1/P2；应用率按已完成成果计算；研发成本不摊入 P1/P2。

### F. 资产 100 万，月折旧 1 万，50/50 分摊

- 资本项目采购成本 `is_capitalized=true`，不计 P02/D01；资产原值 100。
- 月折旧 1 万；分摊 P1/P2 各 0.5 万；P02 各含 0.5 万；D01 扣 1 万。
- 资产净值 = 100 − 累计折旧；处置后不再计提。

### G. 确认 60 万，回款 70 万

- 应收 0，预收 10；不把负数藏进应收。

### H. 合同 100 万，结算 60 万，确认收入 60 万，回款 40 万

- C06 已结算 60；C07 执行率 60%；应收 20；三者来源分别为结算、结算/合同额、收入/回款。

### I. 期初快照

- 期初收入 100（`is_opening=true`）、期初回款 40；F03 应收 60；期间趋势排除期初；驾驶舱标注“含期初余额”。

### J. 外委合同服务两份承揽合同

- 外委 O 60 万，关联承揽 S1/S2，外委分配 40/20；O 仍需关联至少一个项目才能生效。
- 图谱中 O 为外委节点，S1/S2 为承揽节点，两条边权 40/20，合计 60 ≤ O 有效金额。
- 若 O 追加 -10 万变更使有效金额降至 50，合计 60 超额，变更审批被阻断，需先调整分配。
- 外委合同可以没有项目，不再检查 O 与 S1 是否有共同项目（ADR-0023）。

## 6. 数据完整性检查

| 检查 | 级别 | 处理 |
|---|---|---|
| 承揽合同未关联项目 | 阻断 | 草稿允许；ACTIVE 由触发器阻断；外委合同不强制（ADR-0023） |
| 外委合同未关联承揽合同 | 警告 | 新建必填；存量在详情、列表、日检提示 |
| 外委分配合计超外委合同有效金额 | 阻断 | 校验视图 + 金额变更审批触发器 |
| 外委合同累计付款超有效金额 | 阻断 | 服务校验 + 触发器；变更减额/原额下调同样校验（ADR-0024） |
| 承揽项目无承揽合同 | 警告 | 执行中持续提示 |
| 成本缺来源 | 警告 | 无合同且无说明标记 |
| 回款超过合同有效金额 | 警告 | 转预收展示 |
| 项目成本超预算 | 警告 | 驾驶舱风险 |
| 合同分配合计超额 | 阻断 | `v_contract_allocation_check` + 审批触发器 |
| 预算明细合计 ≠ 总额 | 阻断 | `v_budget_item_check` |
| 折旧分摊合计 ≠ 折旧额 | 阻断 | `v_depreciation_check` |
| 资产使用比例合计 > 1 | 阻断 | `v_asset_usage_check` |
| 收入确认超过项目分配额 | 警告 | 标记“超确认” |
| 多项目合同收付款缺 project_id | 警告 | 项目应收应付不完整 |
| 资本化成本未关联资产 | 警告 | 资产形成后补关联 |
| 归档对象仍有未结应收/应付 | 警告 | 归档前提示 |
