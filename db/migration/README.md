# Flyway 迁移

本目录是数据库的可执行基线，按 V1 → V12 顺序执行。`db/schema.sql` 与 `db/seed.sql` 是设计基线，内容与 V1–V5 对应；V6/V7 是应用角色与写入守卫，V8/V9/V10 是编码、外委来源关联与日检视图；V11 是执行分析索引与合同-项目规则调整；V12 是外委付款上限。从 M1 起，结构变更只新增迁移文件，不再直接改已有版本。

| 版本 | 内容 |
|---|---|
| V1 | 组织、账号、密码历史、角色权限、往来单位、附件、导入批次/台账、字典、编号规则与取号函数 |
| V2 | 项目、成员、关系、进度、研发/资本档案、合同、变更、履约节点、结算、预算、资产、折旧、成本与分摊 |
| V3 | 收入、资金、应收应付函数与视图、项目级视图、数据质量检查视图、工时、研发成果、年度目标、审批记录、审计 |
| V4 | 更新时间、禁删、不可变、状态迁移、分配/主体/资本化/导入审核等触发器 |
| V5 | 部门、六类角色、67 个权限点、角色权限映射、字典、编号规则 |
| V6 | 应用数据库角色 `ops_app`：台账禁删、审计/审批只追加、全库禁 TRUNCATE |
| V7 | 归档项目/终止合同的业务写入守卫；合同收付款作为唯一例外 |
| V8 | 往来单位编号规则（`WL` + 年份 + 4 位），按历史同格式编码初始化序列 |
| V9 | 合同之间的外委来源关联：`contract_relation` 增加 `OUTSOURCE_OF`、分配金额/比例列、方向与分配合计触发器 |
| V10 | 外委来源关联的日检视图：未关联承揽、分配合计安全网（“无共同项目”视图在 V11 删除） |
| V11 | 执行分析索引；承揽合同强制关联项目、外委合同不强制；删除“无共同项目”日检视图 |
| V12 | 外委合同累计付款上限：新增/上调付款、变更减额、原额下调均不得使累计付款超过有效金额 |

## 规则

- 迁移文件不写 `BEGIN` / `COMMIT`，由 Flyway 管理事务。
- 不在 V1–V12 中直接改结构；后续变更从 `V13__...sql` 开始，一次迁移一个主题。
- `V5__seed.sql` 是参考数据，使用 `on conflict do nothing` 可重复执行；初始管理员账号由安装脚本生成，首次登录强制改密。
- 无物理删除：财务台账用 `VOID`/红冲，主数据用归档/终止；迁移里已有禁删与禁 TRUNCATE 触发器。
- 禁用 Flyway `clean`；生产环境只允许 forward migration。

## 已验证

2026-12-01 在 `postgres:16-alpine` 上：

1. 新建空数据库，按 V1 → V12 顺序执行，全部成功。
2. 在迁移后的数据库执行 [db/tests/smoke.sql](../tests/smoke.sql)，覆盖：
   - 合同 DRAFT → 关联项目 → ACTIVE；
   - 合同变更、预算、收入确认的 DRAFT → SUBMITTED → APPROVED/CONFIRMED；
   - 结算、成本、收付款、折旧与分摊；
   - 应收/应付/预付/预收、合同有效金额、项目成本、预算视图；
   - `asOf` 历史余额与“asOf 后作废”的还原；
   - 直接插入 APPROVED、删除成本、改已确认收入、TRUNCATE 预算明细、删除最后一条项目关联、有变更后改合同原额、资产形成后再录非资本化采购成本等预期失败场景。

后端集成测试会启动临时 PostgreSQL，由 Flyway 执行 V1–V12，再跑 scope、登录/CSRF/会话、用户与角色、项目/进度/合同/往来单位/附件 API、合同外委关联、审计、限速、写入守卫与日检测试；最近一次 56 tests, 0 failures / 0 errors。V9 的外委关联规则由 `ContractRelationIT` 与 `RelationGraphIT` 覆盖，V10 的日检视图由 `DailyCheckServiceIT` 覆盖，V11 的执行视图与合同-项目规则由 `AnalyticsIT`、`ContractMilestoneIT`、`CashRecordIT` 覆盖，V12 的外委付款上限由 `CashPaymentCapIT` 覆盖。

## 本地执行

```bash
for f in db/migration/V*.sql; do
  psql -U postgres -d ops -v ON_ERROR_STOP=1 -f "$f"
done
psql -U postgres -d ops -v ON_ERROR_STOP=1 -f db/tests/smoke.sql
```

Spring Boot 配置：

```yaml
spring:
  flyway:
    locations: classpath:db/migration
    clean-disabled: true
```
