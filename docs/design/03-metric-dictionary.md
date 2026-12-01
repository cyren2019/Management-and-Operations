# 经营指标字典（v1.1）

> v1.1 依据 [多智能体评审报告](07-review-report.md) 修正：到期/逾期应收应付分层、回款率分母、资金缺口、已承诺、部门利润、折旧与期初口径。
> 所有指标都必须在 `ScopeContext` 下计算；只有 `ALL` 范围才能返回部门总额（ADR-0017）。指标字典是唯一口径来源，报表不得另写 SQL。

## 1. 通用口径

| 约定 | 定义 |
|---|---|
| 期间 | `[periodStart, periodEnd)`，按业务日期归属，Asia/Shanghai |
| 时点 | 余额类指标支持 `asOf`；默认当前 |
| 已确认收入 | `confirmation_status='CONFIRMED' and status='ACTIVE'`，金额按净额（负数红冲） |
| 有效合同 | `contract_status in ('ACTIVE','SUSPENDED','COMPLETED')` |
| 合同当前金额 | `v_contract_current_amount.current_amount` |
| 合同回款 | `direction='IN' and contract_id is not null and status='ACTIVE'`，净额 |
| 合同付款 | `direction='OUT' and contract_id is not null and status='ACTIVE'`，净额 |
| 项目实际成本 | `cost_record(project_id, status='ACTIVE', is_capitalized=false)` + 分摊折旧 |
| 部门公共费用 | `cost_record(project_id is null, status='ACTIVE', is_capitalized=false)` + 未分摊折旧 |
| 期初 | `is_opening=true`；参与余额/累计，默认排除期间趋势；视图输出 `opening_*` |
| 作废 | `status='VOID'` 排除；负数红冲保留并计入净额 |
| 金额单位 | 人民币元，两位小数；一期不做税额换算（ADR-0002） |
| 除零 | 分母为 0 返回 `null`，前端显示“—” |
| 范围 | 每个指标声明可作用范围；下钻明细必须与指标同范围 |

**分层原则**：计划层（履约节点）与会计层（确认收入/成本）不得混用。到期/逾期指标同时给出“计划层”和“会计层”两个口径。

**期间与累计**：P02/P03/P09/P11/R01/R03/D07 必须声明口径；期间口径直接按基表业务日期过滤，累计口径使用 `v_project_cost`。余额指标使用 `fn_contract_receivable(asOf)` / `fn_contract_payable(asOf)`，当前视图只是 `current_date` 的包装。

**执行视图口径（ADR-0022）**：C13–C17、F12–F14、D10 采用资金口径 + 外委口径，统一排除 `is_opening=true`；计划与实际按各自业务日期归月，不做逐笔核销。外委折算比例 = `coalesce(外委分配金额, 外委分配比例 × 外委有效金额) ÷ 外委有效金额`，外委有效金额 ≤ 0 时取 0。只统计直接关联外委合同，不含自营人工、采购与项目公共成本。

**外委付款上限（ADR-0024）**：外委合同累计 `direction='OUT' and status='ACTIVE'` 付款净额（含期初，红冲参与，作废排除）不得超过合同有效金额；新增/上调付款、变更减额、下调原额均阻断。F04/F06 的预付余额只表示"付款超过已归集成本但未超合同额"的部分。

## 2. 合同指标

| 编码 | 指标 | 口径 | 来源 | 下钻 |
|---|---|---|---|---|
| `C01` | 新签承揽合同额 | 期间 `sign_date` 落在区间、`type='SALES'`、非 DRAFT 的 `original_amount` 合计 | `contract` | 合同列表 |
| `C02` | 有效承揽合同总额 | 有效 SALES 合同的 `current_amount` 合计 | `v_contract_current_amount` | 合同列表 |
| `C03` | 有效外委合同额 | 同上，`OUTSOURCE` | 同上 | 合同列表 |
| `C04` | 有效采购合同额 | 同上，`PURCHASE` | 同上 | 合同列表 |
| `C05` | 合同变更金额 | 期间 `change_date` 落在区间且 `status='APPROVED'` 的 `change_amount` 合计 | `contract_change` | 变更列表 |
| `C06` | 已结算金额 | ACTIVE 结算记录的 `amount` 合计（负数红冲净额）；**无结算记录为 0，不回退收入/成本** | `contract_settlement` | 结算记录 |
| `C06a` | 已确认收入/已归集成本 | 承揽合同已确认收入；外委/采购合同已归集成本（非资本化） | `revenue_record` / `cost_record` | 收入/成本明细 |
| `C07` | 合同执行率 | `C06 / current_amount × 100%`；`current_amount <= 0` 返回 null | 计算 | 结算/合同 |
| `C08` | 到期应收（计划层） | 有效 SALES 合同 `COLLECTION` 节点 `planned_date <= cutoff` 的 `planned_amount` 合计；**无节点回退 0** | `contract_milestone` | 节点列表 |
| `C09` | 逾期应收（会计层） | 逐合同 `max(0, min(该合同到期计划额, 已确认收入) − 合同回款)`；到期计划额 = COLLECTION 节点 `planned_date <= cutoff` 合计；无 COLLECTION 节点时：合同 `end_date <= cutoff` 则取 **F03（已确认收入 − 回款）**，否则 0；合同集合为非 DRAFT（含 TERMINATED），不沿用 C08 的“有效合同”过滤 | 计算 | 合同/节点/收入 |
| `C10` | 即将到期合同 | 有效合同且 `end_date` 在 cutoff 后 30 天内 | `contract` | 合同列表 |
| `C11` | 合同额结构 | 按合同类型汇总有效金额及占比 | `v_contract_current_amount` | 合同列表 |
| `C12` | 合同结算进度 | 按结算阶段汇总 ACTIVE 结算金额 | `contract_settlement` | 结算记录 |
| `C13` | 承揽合同计划回款（月度） | 合同 `COLLECTION` 节点按 `planned_date` 归月，金额原值 | `contract_milestone` | 节点列表 |
| `C14` | 承揽合同实际回款（月度） | 合同 `cash_record` IN、ACTIVE、非期初，按 `transaction_date` 归月，负数红冲参与净额 | `cash_record` | 流水 |
| `C15` | 承揽合同计划外委支出（月度） | 关联外委合同 `PAYMENT` 节点 × 外委分配比例，按 `planned_date` 归月 | `contract_relation` + `contract_milestone` | 外委节点 |
| `C16` | 承揽合同实际外委付款（月度） | 关联外委合同 `cash_record` OUT × 外委分配比例，按 `transaction_date` 归月 | `contract_relation` + `cash_record` | 外委流水 |
| `C17` | 承揽合同执行汇总 | C13–C16 全期间累计；计划回款差额、外委付款差额均按计划 − 实际，不作核销 | 计算 | 月度明细 / 外委 |

## 3. 项目指标

| 编码 | 指标 | 口径 | 来源 | 下钻 |
|---|---|---|---|---|
| `P01` | 项目确认收入 | 项目已确认收入合计（期间或累计） | `revenue_record` | 收入记录 |
| `P02` | 项目实际成本 | `cost_record`（非资本化）+ 分摊折旧（`v_project_cost.total_cost`） | `v_project_cost` | 成本 + 折旧分摊 |
| `P03` | 项目毛利 | `P01 − P02` | 计算 | 收入/成本 |
| `P04` | 项目毛利率 | `P03 / P01 × 100%` | 计算 | 同上 |
| `P05` | 项目预算总额 | 当前 APPROVED 预算版本总额 | `v_project_current_budget` | 预算版本 |
| `P06` | 预算执行率 | `P02 / P05 × 100%`；无预算 null | 计算 | 预算明细 |
| `P07` | 已承诺金额 | 逐合同：`max(0, 分配额 − 该合同已在该项目归集的成本)`；分配额 = `coalesce(allocated_amount, ratio × current_amount)`；仅外委/采购合同，排除 TERMINATED | `project_contract_relation` + `cost_record` | 合同列表 |
| `P08` | 预计剩余成本 | 取**同一最新预测版本**（按 `forecast_period desc` 取整行）的 `estimated_remaining_cost`；无预测返回 null | `project_forecast` | 预计记录 |
| `P09` | 预计总成本 | `P02（累计） + P08`；P08 为 null 时返回 null | 计算 | 成本/预计 |
| `P10` | 预计项目总收入 | 同一最新预测版本的 `estimated_total_revenue`；若为空，回退 REVENUE_SOURCE 合同分配额合计；两者都无可返回 null | `project_forecast` / 关联 | 预计/合同 |
| `P11` | 预计项目利润 | `P10 − P09`；P10 或 P09 为 null 时返回 null，并在 D05 单列“无预计” | 计算 | 同上 |
| `P12` | 项目回款 | `cash_record.project_id = 项目` 的 IN 净额 | `cash_record` | 流水 |
| `P13` | 项目应收余额 | `max(0, P01累计 − P12)`；同时返回项目预收 `max(0, P12 − P01累计)` | 计算 | 收入/回款 |
| `P14` | 项目现金流 | 项目回款 − 项目付款（均按 `project_id`） | `cash_record` | 流水 |
| `P15` | 项目成本结构 | 按成本分类汇总 `P02` 的成本部分（不含折旧单列） | `cost_record` | 成本明细 |
| `P16` | 项目经营排行 | 按 `P03` 或 `P11` 排序 | 计算 | 项目详情 |
| `P17` | 按分类已付款 | 合同付款按该合同各成本分类的已归集成本比例分摊；无成本的合同不参与 | `cash_record` + `cost_record` | 合同/成本 |
| `P18` | 项目进度 | 最新期间 `project_progress.progress_percent` | `v_project_latest_progress` | 进度历史 |

## 4. 资金指标

| 编码 | 指标 | 口径 | 来源 | 下钻 |
|---|---|---|---|---|
| `F01` | 累计回款 | 合同回款累计（含期初；期间口径排除期初） | `cash_record` | 流水 |
| `F02` | 累计付款 | 合同付款累计（含期初；期间口径排除期初） | `cash_record` | 流水 |
| `F03` | 应收余额 | `Σ fn_contract_receivable(asOf).receivable_balance` | 函数（asOf） | 合同明细 |
| `F04` | 应付余额 | `Σ fn_contract_payable(asOf).payable_balance`；含资本化采购的未付金额（P02/D01 不含） | 函数（asOf） | 合同明细 |
| `F05` | 预收余额 | `Σ advance_balance` | 函数（asOf） | 合同明细 |
| `F06` | 预付余额 | `Σ prepaid_balance` | 函数（asOf） | 合同明细 |
| `F07` | 回款率 | 分子 = `min(期间合同回款（排除期初）, 分母)`；分母 = 期初逾期未收（asOf periodStart）+ 本期新增到期（无节点合同按 `end_date` 归入）；预收不计入分子；分母 0 返回 null | 计算 | 到期节点/回款 |
| `F08` | 现金流 | 期间全部 IN 净额 − OUT 净额（含退款/红冲） | `cash_record` | 流水 |
| `F09` | 逾期应付 | 逐合同 `max(0, min(PAYMENT 节点到期额, 关联成本) − 合同付款)`；无节点时合同 `end_date <= cutoff` 则取 **F04（关联成本 − 付款）**，否则 0；合同集合含 TERMINATED | 计算 | 合同/节点/成本 |
| `F10` | 资金缺口（未覆盖成本） | 逐项目 `max(0, P08 + 项目应付 − P13 − 项目预收)`；项目应付不含资本化采购与资产购置付款；不把预计未来回款计入 | 计算 | 项目列表 |
| `F11` | 月度收付款趋势 | 按 `transaction_date` 月份汇总流入/流出净额；期间排除期初 | `cash_record` | 流水 |
| `F12` | 月度实际回款 | 全部 `cash_record` IN、ACTIVE、非期初，按月份汇总，并输出资金类型构成 | `cash_record` | 流水 |
| `F13` | 月度实际付款 | 全部 `cash_record` OUT、ACTIVE、非期初，按月份汇总，并输出资金类型构成 | `cash_record` | 流水 |
| `F14` | 下月计划回款 | 有效承揽合同（ACTIVE/SUSPENDED）下一自然月到期的 `COLLECTION` 节点计划额原值，不扣减已回款 | `contract_milestone` | 节点列表 |

## 5. 部门指标

| 编码 | 指标 | 口径 | 来源 | 下钻 |
|---|---|---|---|---|
| `D01` | 部门经营利润（管理口径） | 已确认收入 − 全部 ACTIVE 非资本化成本（项目 + 公共） − 全部 ACTIVE 折旧（分摊 + 未分摊）。PRD 7.4 的“其他应计期间费用”一期以 `cost_record(project_id null, cost_category='OTHER')` 承载；未录入则不计，属已知口径约定 | `revenue_record` + `cost_record` + `depreciation_record` | 收入/成本/折旧 |
| `D02` | 部门毛利率 | `D01 / 已确认收入 × 100%` | 计算 | 同上 |
| `D03` | 目标达成率 | 实际值 / `annual_target` 对应目标 × 100%（新签、收入、利润、回款） | `annual_target` + 各指标 | 目标页 |
| `D04` | 超预算项目 | `P02 / P05 > 100%` 的项目；无预算单列 | 计算 | 项目列表 |
| `D05` | 预计亏损项目 | `P11 < 0`；P11 为 null 单列“无预计” | 计算 | 项目列表 |
| `D06` | 长期未结算项目 | ACTIVE 且最近一次收入确认距今 > 180 天（或从未确认且实际开始 > 180 天） | `project` + `revenue_record` | 项目列表 |
| `D07` | 月度经营趋势 | 按月汇总新签、收入、成本（含折旧）、利润、回款；期间排除期初 | 各指标 | 明细列表 |
| `D08` | 业务结构 | 承揽/外委/采购按合同有效金额，研发/资本按期间项目成本；外委/采购合同额不再重复计入研发/资本成本 | 各模块 | 对应列表 |
| `D09` | 资本投入结构 | 按投资类别/资本项目汇总期间资本投入 | `capital_project_profile` + `cost_record` | 资本项目 |
| `D10` | 承揽合同执行排行 | 非 DRAFT 承揽合同按本年回款降序；输出累计回款、累计外委付款、本年回款、计划完成率（累计回款 ÷ 收款节点合计） | `contract` + `cash_record` + `contract_milestone` | 合同执行页签 |

## 6. 研发与资产指标

| 编码 | 指标 | 口径 | 来源 | 下钻 |
|---|---|---|---|---|
| `R01` | 研发投入 | RD 项目非资本化成本 + 分摊折旧 | `cost_record` + `v_project_depreciation` | 成本/折旧 |
| `R02` | 研发投入结构 | 按成本分类汇总 `R01` | `cost_record` | 成本明细 |
| `R03` | 研发预算执行率 | 同 `P06`，限 RD 项目 | 计算 | 预算 |
| `R04` | 研发成果数 | 成果总数 / 已完成成果数（`completed_date` 非空） | `rd_deliverable` | 成果列表 |
| `R05` | 研发成果应用率 | 已应用成果数 / 已完成成果数 × 100%；已完成为 0 返回 null | `rd_deliverable_application` | 成果列表 |
| `A01` | 资本投入 | 期间 CAPITAL 项目成本（含资本化） + 期间新增且未挂资本项目的资产原值；资本化成本关联的资产必须填写资本项目，否则单列“未归属资产”并告警 | `cost_record` + `asset` | 资本项目/资产 |
| `A02` | 资产原值合计 | 未处置资产 `original_value` 合计；已处置单独展示 | `asset` | 资产台账 |
| `A03` | 资产净值 | 未处置资产 `原值 − ACTIVE 折旧` | `asset` + `depreciation_record` | 资产台账 |
| `A04` | 期间折旧额 | 期间 ACTIVE 折旧合计（净额） | `depreciation_record` | 折旧记录 |
| `A05` | 资产利用率 | 使用中资产数 / 未处置资产数 × 100% | `asset` | 资产台账 |
| `A06` | 资产使用分布 | 按期间过滤 `asset_usage`（区间与统计期间相交），按项目汇总 `原值 × 使用比例`；折旧分摊另列 | `asset_usage` | 项目列表 |

## 7. 风险指标与驾驶舱映射

| 驾驶舱风险卡片 | 指标 | 展示 |
|---|---|---|
| 超预算项目 | `D04` | 数量 + 前 5 |
| 预计亏损项目 | `D05` | 数量 + 前 5；无预计单列 |
| 逾期应收合同 | `C09` | 金额 + 合同列表；与 F03 对账 |
| 即将到期合同 | `C10` | 数量 + 合同列表 |
| 长期未结算项目 | `D06` | 数量 + 项目列表 |
| 资金缺口项目 | `F10` | 金额 + 项目列表，标注”未覆盖成本” |
| 月度回款/付款/计划回款 | `F12` / `F13` / `F14` | 12 个月柱线图；实际按资金类型堆叠，计划为收款节点虚线；下月计划单独卡片 |
| 承揽合同执行 | `D10` | 前 20 份合同表 + 执行情况页签（C13–C17） |

## 8. 下钻与追溯

1. 每个指标返回口径说明、数据来源、下钻参数、`scope` 与 `asOf`。
2. 下钻明细与指标同范围；越权对象 404。
3. 明细行合计与指标值一致（比率指标返回分子/分母，不强行加总）。
4. 计划层指标（C08/F09 节点部分）下钻到节点；会计层指标（C09/F09）下钻到收入/成本/流水，并显示“计划 vs 会计”差异。
5. 期初部分在明细中单独标识，期间趋势默认排除。

## 9. 实现与性能

- 基础视图：`v_contract_current_amount`、`v_contract_settlement`、`v_contract_receivable`、`v_contract_payable`、`v_project_receivable`、`v_project_payable`、`v_project_depreciation`、`v_project_cost`、`v_project_current_budget`、`v_project_latest_progress`。
- 历史余额：`fn_contract_receivable(asOf)`、`fn_contract_payable(asOf)`；当前视图只包装 `current_date`。
- 校验视图：`v_contract_allocation_check`、`v_cost_allocation_check`、`v_budget_item_check`、`v_depreciation_check`、`v_asset_usage_check`、`v_cash_missing_project_check`、`v_cost_relation_check`、`v_revenue_relation_check`、`v_milestone_contract_check`、`v_asset_usage_allocation_check`、`v_capitalized_cost_check`、`v_capitalized_duplicate_expense_check`，供日检与异常中心使用。前五项为强校验（异常需处理），其余为数据质量告警。
- 指标 SQL 必须把 `ScopeContext` 下推；禁止先取全量再内存过滤。
- 缓存键含范围指纹与域版本；single-flight 重建；余额指标按 `asOf` 缓存。
- 10 万流水实测超过 3 秒时，优先加部分索引/物化视图，不在报表侧写临时 SQL。
