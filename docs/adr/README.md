# 架构决策记录（ADR）

| 编号 | 决策 | 状态 |
|---|---|---|
| [0001](0001-standalone-system-with-pms-as-execution-domain.md) | 经营平台独立建设，PMS 仅作为执行域 | accepted |
| [0002](0002-no-tax-conversion-in-v1.md) | 一期不做税额换算，含税状态仅作为合同属性 | accepted |
| [0003](0003-three-layer-money-model.md) | 收入、应收、回款分三层，回款不逐笔核销 | accepted |
| [0004](0004-cost-and-payment-separated.md) | 成本与付款分离，成本记录不保存付款状态 | accepted |
| [0005](0005-supplement-as-contract-change.md) | 补充协议作为合同变更，不建独立合同 | accepted |
| [0006](0006-single-metric-definition-layer.md) | 全系统单一指标口径层 | accepted |
| [0007](0007-role-for-modules-relations-for-data.md) | 角色管模块，关系管数据 | accepted |
| [0008](0008-excel-import-row-transactions-and-batch-undo.md) | Excel 导入按行独立事务，批次可条件撤销 | accepted |
| [0009](0009-audit-log-append-only-business-history-explicit.md) | 审计日志只追加，业务历史由显式实体承担 | accepted |
| [0010](0010-fixed-top-level-types-configurable-dictionaries.md) | 顶层类型固定，子类型与分类可配置 | accepted |
| [0011](0011-single-level-approval-for-three-documents.md) | 仅三类单据需要单级审核 | accepted |
| [0012](0012-unified-counterparty-master-data.md) | 客户与供应商统一为往来单位主数据 | accepted |
| [0013](0013-department-overhead-as-projectless-cost.md) | 部门公共费用并入成本记录，用空项目区分 | accepted |
| [0014](0014-labor-cost-confirmed-not-generated.md) | 人工成本由财务确认，不自动从工时生成 | accepted |
| [0015](0015-capitalized-purchase-vs-expense.md) | 资本化购置与费用化成本必须显式区分 | accepted |
| [0016](0016-depreciation-single-source.md) | 折旧以折旧记录为唯一源，指标层计入成本 | accepted |
| [0017](0017-scope-through-all-read-paths.md) | 数据范围贯穿所有读取出口与指标缓存 | accepted |
| [0018](0018-contract-settlement-entity.md) | 合同结算单独立实体，已结算金额以结算记录为准 | accepted |
| [0019](0019-project-contract-graph-as-g6-network.md) | 项目-合同关联图谱采用 G6 网络图，独立页面呈现 | superseded by 0021 |
| [0020](0020-counterparty-auto-code-with-legacy-codes.md) | 往来单位统一自动编码，与历史手工编码并存 | accepted |
| [0021](0021-contract-graph-on-contract-relations.md) | 关联图谱改为合同-合同关联，外委合同必须关联承揽合同 | accepted |
| [0022](0022-contract-execution-cash-and-outsource-scope.md) | 承揽合同执行视图采用资金口径与外委口径 | accepted |
| [0023](0023-sales-requires-project-outsource-does-not.md) | 承揽合同强制关联项目，外委合同不强制 | accepted |
| [0024](0024-outsource-payment-cap.md) | 外委合同累计付款不得超过合同有效金额 | accepted |
