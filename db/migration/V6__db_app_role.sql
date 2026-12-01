-- V6: 应用数据库角色
-- 应用使用 ops_app 组角色；部署时创建登录用户并 GRANT ops_app 即可。
-- 财务台账禁删；审计/审批只追加；全库禁 TRUNCATE。

do $$
begin
    if not exists (select 1 from pg_roles where rolname = 'ops_app') then
        create role ops_app nologin;
    end if;
end;
$$;

grant usage on schema public to ops_app;
grant select, insert, update, delete on all tables in schema public to ops_app;
grant usage, select on all sequences in schema public to ops_app;

-- 台账与主数据不做物理删除
revoke delete on
    project, contract, asset, counterparty,
    cost_record, revenue_record, cash_record,
    contract_settlement, depreciation_record,
    contract_change, budget_version,
    audit_log, approval_record, attachment
from ops_app;

-- 审计与审批记录只追加
revoke update, delete on audit_log, approval_record from ops_app;

-- 任何业务表都不允许 TRUNCATE
revoke truncate on all tables in schema public from ops_app;

-- 未来新增表默认不自动授权，需由新迁移显式 grant
