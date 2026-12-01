-- V2: 项目、合同、预算、资本化资产、折旧、成本

-- 项目
-- ------------------------------------------------------------

create table project (
    id                 bigint generated always as identity primary key,
    project_code       varchar(32)  not null unique,
    project_name       varchar(200) not null,
    project_type       varchar(20)  not null
                       check (project_type in ('SALES', 'RD', 'CAPITAL', 'INTERNAL')),
    project_status     varchar(20)  not null default 'PENDING'
                       check (project_status in ('PENDING', 'ACTIVE', 'SUSPENDED',
                                                 'COMPLETED', 'ARCHIVED')),
    department_id      bigint       not null references department(id),
    manager_id         bigint       not null references app_user(id),
    customer_id        bigint references counterparty(id),
    project_source     varchar(32),
    planned_start_date date,
    planned_end_date   date,
    actual_start_date  date,
    actual_end_date    date,
    project_goal       text,
    description        text,
    archived_at        timestamptz,
    archived_by        bigint references app_user(id),
    archive_reason     varchar(500),
    created_by         bigint references app_user(id),
    updated_by         bigint references app_user(id),
    created_at         timestamptz  not null default now(),
    updated_at         timestamptz  not null default now(),
    version            bigint       not null default 0,
    constraint ck_project_plan_dates
        check (planned_end_date is null or planned_start_date is null
               or planned_end_date >= planned_start_date),
    constraint ck_project_actual_dates
        check (actual_end_date is null or actual_start_date is null
               or actual_end_date >= actual_start_date),
    constraint ck_project_archive
        check (project_status <> 'ARCHIVED' or
               (archived_at is not null and archived_by is not null and archive_reason is not null))
);

create index ix_project_manager on project (manager_id);
create index ix_project_type_status on project (project_type, project_status);
create index ix_project_department on project (department_id);

-- 项目成员；负责人由 project.manager_id 表达，不在此表重复
create table project_member (
    id          bigint generated always as identity primary key,
    project_id  bigint      not null references project(id),
    user_id     bigint      not null references app_user(id),
    member_role varchar(20) not null check (member_role in ('MEMBER', 'OBSERVER')),
    created_by  bigint references app_user(id),
    created_at  timestamptz not null default now(),
    unique (project_id, user_id)
);

create index ix_project_member_user on project_member (user_id);

create table project_relation (
    id                 bigint generated always as identity primary key,
    project_id         bigint      not null references project(id),
    related_project_id bigint      not null references project(id),
    relation_type      varchar(20) not null
                       check (relation_type in ('PARENT_CHILD', 'RELATED')),
    description        varchar(300),
    created_by         bigint references app_user(id),
    created_at         timestamptz not null default now(),
    unique (project_id, related_project_id, relation_type),
    constraint ck_project_relation_self check (project_id <> related_project_id)
);

create table project_forecast (
    id                       bigint generated always as identity primary key,
    project_id               bigint        not null references project(id),
    forecast_period          char(7)       not null,
    estimated_remaining_cost numeric(18,2) not null check (estimated_remaining_cost >= 0),
    estimated_total_revenue  numeric(18,2) check (estimated_total_revenue >= 0),
    remark                   varchar(500),
    created_by               bigint references app_user(id),
    created_at               timestamptz   not null default now(),
    version                  bigint        not null default 0,
    unique (project_id, forecast_period)
);

create table project_progress (
    id               bigint generated always as identity primary key,
    project_id       bigint       not null references project(id),
    period           char(7)      not null,
    progress_percent numeric(5,2) not null check (progress_percent between 0 and 100),
    remark           varchar(500),
    created_by       bigint references app_user(id),
    created_at       timestamptz  not null default now(),
    unique (project_id, period)
);

create or replace view v_project_latest_progress as
select distinct on (project_id)
       project_id, period, progress_percent, remark, created_at
from project_progress
order by project_id, period desc;

-- 研发项目扩展档案（1:1）
create table rd_project_profile (
    project_id          bigint primary key references project(id),
    research_direction  varchar(200),
    technical_goal      text,
    technical_route     text,
    maturity_level      varchar(32),
    research_start_date date,
    research_end_date   date,
    rd_leader_id        bigint references app_user(id),
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now(),
    version             bigint      not null default 0
);

-- 资本项目扩展档案（1:1）
create table capital_project_profile (
    project_id          bigint primary key references project(id),
    investment_category varchar(64),
    investment_plan     text,
    benefit_description text,
    completion_percent  numeric(5,2) check (completion_percent between 0 and 100),
    created_at          timestamptz  not null default now(),
    updated_at          timestamptz  not null default now(),
    version             bigint       not null default 0
);

-- ------------------------------------------------------------
-- 合同
-- ------------------------------------------------------------

create table contract (
    id                 bigint generated always as identity primary key,
    contract_code      varchar(32)   not null unique,
    contract_name      varchar(200)  not null,
    contract_type      varchar(20)   not null
                       check (contract_type in ('SALES', 'OUTSOURCE', 'PURCHASE', 'OTHER')),
    contract_direction varchar(3)    not null check (contract_direction in ('IN', 'OUT')),
    customer_id        bigint references counterparty(id),
    supplier_id        bigint references counterparty(id),
    sign_date          date,
    start_date         date,
    end_date           date,
    original_amount    numeric(18,2) not null check (original_amount >= 0),
    tax_status         varchar(20)   not null default 'UNCONFIRMED'
                       check (tax_status in ('INCLUDED', 'EXCLUDED', 'UNCONFIRMED')),
    tax_rate           numeric(9,6)  check (tax_rate is null or (tax_rate >= 0 and tax_rate <= 1)),
    contract_status    varchar(20)   not null default 'DRAFT'
                       check (contract_status in ('DRAFT', 'ACTIVE', 'SUSPENDED',
                                                  'COMPLETED', 'TERMINATED')),
    owner_id           bigint        not null references app_user(id),
    remark             text,
    completed_at       timestamptz,
    terminated_at      timestamptz,
    terminated_by      bigint references app_user(id),
    terminate_reason   varchar(500),
    created_by         bigint references app_user(id),
    updated_by         bigint references app_user(id),
    created_at         timestamptz   not null default now(),
    updated_at         timestamptz   not null default now(),
    version            bigint        not null default 0,
    constraint ck_contract_dates
        check (end_date is null or start_date is null or end_date >= start_date),
    constraint ck_contract_direction_by_type check (
        (contract_type = 'SALES' and contract_direction = 'IN') or
        (contract_type in ('OUTSOURCE', 'PURCHASE') and contract_direction = 'OUT') or
        (contract_type = 'OTHER')
    ),
    -- 恰有一个外部主体：收入合同挂客户，支出合同挂供应商
    constraint ck_contract_external_party check (
        (contract_direction = 'IN' and customer_id is not null and supplier_id is null) or
        (contract_direction = 'OUT' and supplier_id is not null and customer_id is null)
    ),
    constraint ck_contract_terminate_reason
        check (contract_status <> 'TERMINATED' or
               (terminated_at is not null and terminated_by is not null and terminate_reason is not null))
);

create index ix_contract_type_status on contract (contract_type, contract_status);
create index ix_contract_owner on contract (owner_id);
create index ix_contract_sign_date on contract (sign_date);
create index ix_contract_customer on contract (customer_id);
create index ix_contract_supplier on contract (supplier_id);
create index ix_contract_status_end on contract (contract_status, end_date);

-- 项目与合同的多对多关联；分配金额与分配比例二选一（金额优先）
create table project_contract_relation (
    id                bigint generated always as identity primary key,
    project_id        bigint        not null references project(id),
    contract_id       bigint        not null references contract(id),
    relation_type     varchar(20)   not null
                      check (relation_type in ('REVENUE_SOURCE', 'OUTSOURCE_COST',
                                               'PURCHASE_COST', 'OTHER')),
    allocated_amount  numeric(18,2) check (allocated_amount is null or allocated_amount >= 0),
    allocated_ratio   numeric(9,6)  check (allocated_ratio is null or
                                           (allocated_ratio >= 0 and allocated_ratio <= 1)),
    allocation_method varchar(32),
    description       varchar(500),
    created_by        bigint references app_user(id),
    created_at        timestamptz   not null default now(),
    unique (project_id, contract_id),
    constraint ck_pcr_allocation
        check (allocated_amount is not null or allocated_ratio is not null)
);

create index ix_pcr_contract on project_contract_relation (contract_id);

-- 合同变更；仅 APPROVED 影响合同有效金额
create table contract_change (
    id              bigint generated always as identity primary key,
    contract_id     bigint        not null references contract(id),
    change_no       int           not null,
    change_type     varchar(20)   not null
                    check (change_type in ('AMOUNT', 'TERMS', 'SUPPLEMENT')),
    change_amount   numeric(18,2) not null default 0,
    change_date     date          not null,
    effective_date  date,
    status          varchar(20)   not null default 'DRAFT'
                    check (status in ('DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED')),
    before_amount   numeric(18,2),
    after_amount    numeric(18,2),
    description     text,
    attachment_id   bigint references attachment(id),
    submitted_by    bigint references app_user(id),
    submitted_at    timestamptz,
    approved_by     bigint references app_user(id),
    approved_at     timestamptz,
    rejected_by     bigint references app_user(id),
    rejected_at     timestamptz,
    reject_reason   varchar(500),
    created_by      bigint references app_user(id),
    created_at      timestamptz   not null default now(),
    updated_at      timestamptz   not null default now(),
    version         bigint        not null default 0,
    unique (contract_id, change_no),
    constraint ck_change_amount_consistency
        check (change_type <> 'AMOUNT' or
               (before_amount is not null and after_amount is not null
                and after_amount = before_amount + change_amount
                and change_amount <> 0)),
    constraint ck_change_non_amount_zero
        check (change_type = 'AMOUNT' or change_amount = 0),
    constraint ck_change_reviewer
        check (approved_by is null or submitted_by is null or approved_by <> submitted_by),
    constraint ck_change_approved_fields
        check (status <> 'APPROVED' or
               (approved_by is not null and approved_at is not null
                and submitted_by is not null and submitted_at is not null
                and approved_by <> submitted_by)),
    constraint ck_change_submitted_fields
        check (status <> 'SUBMITTED' or (submitted_by is not null and submitted_at is not null)),
    constraint ck_change_rejected_fields
        check (status <> 'REJECTED' or
               (rejected_by is not null and rejected_at is not null and reject_reason is not null))
);

create index ix_contract_change_contract on contract_change (contract_id, status);
create index ix_contract_change_status_date on contract_change (status, change_date);

-- 补充协议作为独立交易时，与原合同的关系
create table contract_relation (
    id                  bigint generated always as identity primary key,
    contract_id         bigint      not null references contract(id),
    related_contract_id bigint      not null references contract(id),
    relation_type       varchar(20) not null
                        check (relation_type in ('SUPPLEMENT_OF', 'RELATED')),
    description         varchar(500),
    created_by          bigint references app_user(id),
    created_at          timestamptz not null default now(),
    unique (contract_id, related_contract_id, relation_type),
    constraint ck_contract_relation_self check (contract_id <> related_contract_id)
);

-- 履约节点（计划层）
create table contract_milestone (
    id              bigint generated always as identity primary key,
    contract_id     bigint        not null references contract(id),
    seq_no          int           not null default 1,
    milestone_type  varchar(20)   not null
                    check (milestone_type in ('DELIVERY', 'COLLECTION', 'PAYMENT')),
    milestone_name  varchar(200)  not null,
    planned_date    date,
    planned_amount  numeric(18,2) not null default 0 check (planned_amount >= 0),
    completed       boolean       not null default false,
    completed_date  date,
    acceptance_result varchar(200),
    remark          varchar(500),
    created_by      bigint references app_user(id),
    created_at      timestamptz   not null default now(),
    unique (contract_id, seq_no)
);

create index ix_milestone_planned_date on contract_milestone (planned_date);

-- 合同结算记录（D2）
create table contract_settlement (
    id              bigint generated always as identity primary key,
    settlement_code varchar(32)   not null unique,
    contract_id     bigint        not null references contract(id),
    settlement_date date          not null,
    amount          numeric(18,2) not null check (amount <> 0),
    settlement_stage varchar(20)  not null default 'PROGRESS'
                    check (settlement_stage in ('PROGRESS', 'FINAL', 'OTHER')),
    basis           varchar(500),
    attachment_id   bigint references attachment(id),
    is_opening      boolean       not null default false,
    status          varchar(20)   not null default 'ACTIVE'
                    check (status in ('ACTIVE', 'VOID')),
    voided_at       timestamptz,
    voided_by       bigint references app_user(id),
    void_reason     varchar(500),
    reversal_of_id  bigint references contract_settlement(id),
    created_by      bigint references app_user(id),
    created_at      timestamptz   not null default now(),
    updated_at      timestamptz   not null default now(),
    version         bigint        not null default 0,
    constraint ck_settlement_reversal
        check (amount > 0 or reversal_of_id is not null or void_reason is not null),
    constraint ck_settlement_void_fields
        check (status <> 'VOID' or
               (voided_at is not null and voided_by is not null and void_reason is not null)),
    constraint ck_settlement_void_reverse
        check (status = 'VOID' or (voided_at is null and voided_by is null))
);

create index ix_settlement_contract on contract_settlement (contract_id, status, settlement_date);

-- 合同当前有效金额视图
create or replace view v_contract_current_amount as
select c.id as contract_id,
       c.contract_code,
       c.contract_type,
       c.contract_direction,
       c.contract_status,
       c.original_amount,
       coalesce(sum(cc.change_amount) filter (where cc.status = 'APPROVED'), 0)::numeric(18,2)
           as approved_change_amount,
       (c.original_amount
        + coalesce(sum(cc.change_amount) filter (where cc.status = 'APPROVED'), 0)
       )::numeric(18,2) as current_amount
from contract c
left join contract_change cc on cc.contract_id = c.id
group by c.id;

-- 合同结算合计
create or replace view v_contract_settlement as
select c.id as contract_id,
       coalesce(sum(s.amount) filter (where s.status = 'ACTIVE'), 0)::numeric(18,2)
           as settled_amount,
       coalesce(sum(s.amount) filter (where s.status = 'ACTIVE' and s.is_opening), 0)::numeric(18,2)
           as opening_settled_amount,
       count(s.id) filter (where s.status = 'ACTIVE') as settlement_count
from contract c
left join contract_settlement s on s.contract_id = c.id
group by c.id;

-- 合同分配超额检查（金额优先，比例按当前金额折算）
create or replace view v_contract_allocation_check as
select pcr.contract_id,
       sum(coalesce(pcr.allocated_amount,
                    pcr.allocated_ratio * v.current_amount))::numeric(18,2) as allocated_total,
       v.current_amount
from project_contract_relation pcr
join v_contract_current_amount v on v.contract_id = pcr.contract_id
group by pcr.contract_id, v.current_amount
having sum(coalesce(pcr.allocated_amount,
                    pcr.allocated_ratio * v.current_amount)) > v.current_amount;

-- ------------------------------------------------------------
-- 预算
-- ------------------------------------------------------------

create table budget_version (
    id             bigint generated always as identity primary key,
    project_id     bigint        not null references project(id),
    version_no     int           not null,
    version_type   varchar(20)   not null check (version_type in ('INITIAL', 'ADJUSTMENT')),
    status         varchar(20)   not null default 'DRAFT'
                   check (status in ('DRAFT', 'SUBMITTED', 'APPROVED',
                                     'REJECTED', 'SUPERSEDED')),
    total_amount   numeric(18,2) not null default 0 check (total_amount >= 0),
    is_opening     boolean       not null default false,
    remark         varchar(500),
    submitted_by   bigint references app_user(id),
    submitted_at   timestamptz,
    approved_by    bigint references app_user(id),
    approved_at    timestamptz,
    rejected_by    bigint references app_user(id),
    rejected_at    timestamptz,
    reject_reason  varchar(500),
    created_by     bigint references app_user(id),
    created_at     timestamptz   not null default now(),
    updated_at     timestamptz   not null default now(),
    version        bigint        not null default 0,
    unique (project_id, version_no),
    constraint ck_budget_reviewer
        check (approved_by is null or submitted_by is null or approved_by <> submitted_by),
    constraint ck_budget_approved_fields
        check (status <> 'APPROVED' or
               (approved_by is not null and approved_at is not null
                and submitted_by is not null and submitted_at is not null
                and approved_by <> submitted_by)),
    constraint ck_budget_submitted_fields
        check (status <> 'SUBMITTED' or (submitted_by is not null and submitted_at is not null)),
    constraint ck_budget_rejected_fields
        check (status <> 'REJECTED' or
               (rejected_by is not null and rejected_at is not null and reject_reason is not null))
);

-- 同一项目同一时间只允许一个已批准版本
create unique index ux_budget_one_approved
    on budget_version (project_id) where status = 'APPROVED';

create table budget_item (
    id                bigint generated always as identity primary key,
    budget_version_id bigint        not null references budget_version(id),
    cost_category     varchar(64)   not null,
    amount            numeric(18,2) not null check (amount >= 0),
    remark            varchar(300),
    unique (budget_version_id, cost_category)
);

create or replace view v_project_current_budget as
select p.id as project_id,
       bv.id as budget_version_id,
       bv.version_no,
       bv.total_amount
from project p
left join budget_version bv
       on bv.project_id = p.id and bv.status = 'APPROVED';

create or replace view v_budget_item_check as
select bv.id as budget_version_id,
       bv.project_id,
       bv.total_amount,
       coalesce(sum(bi.amount), 0)::numeric(18,2) as item_total
from budget_version bv
left join budget_item bi on bi.budget_version_id = bv.id
where bv.status in ('SUBMITTED', 'APPROVED')
group by bv.id, bv.project_id, bv.total_amount
having bv.total_amount <> coalesce(sum(bi.amount), 0);

-- ------------------------------------------------------------
-- 资产（先于成本创建，供 cost_record.asset_id 引用）
-- ------------------------------------------------------------

create table asset (
    id                  bigint generated always as identity primary key,
    asset_code          varchar(32)   not null unique,
    asset_name          varchar(200)  not null,
    asset_category      varchar(64),
    spec_model          varchar(200),
    purchase_date       date,
    original_value      numeric(18,2) not null default 0 check (original_value >= 0),
    capitalized_value   numeric(18,2) not null default 0 check (capitalized_value >= 0),
    is_opening          boolean       not null default false,
    depreciation_method varchar(32),
    useful_life_months  int           check (useful_life_months is null or useful_life_months > 0),
    department_id       bigint references department(id),
    responsible_user_id bigint references app_user(id),
    usage_status        varchar(20)   not null default 'IDLE'
                        check (usage_status in ('IN_USE', 'IDLE', 'DISPOSED')),
    disposal_date       date,
    disposal_amount     numeric(18,2),
    disposal_reason     varchar(500),
    disposed_by         bigint references app_user(id),
    disposed_at         timestamptz,
    capital_project_id  bigint references project(id),
    source_contract_id  bigint references contract(id),
    remark              text,
    created_by          bigint references app_user(id),
    created_at          timestamptz   not null default now(),
    updated_at          timestamptz   not null default now(),
    version             bigint        not null default 0,
    constraint ck_asset_disposal
        check (usage_status <> 'DISPOSED' or
               (disposal_date is not null and disposed_by is not null and disposed_at is not null))
);

create index ix_asset_capital_project on asset (capital_project_id);
create index ix_asset_responsible on asset (responsible_user_id);

create table asset_usage (
    id               bigint generated always as identity primary key,
    asset_id         bigint       not null references asset(id),
    project_id       bigint       not null references project(id),
    allocation_ratio numeric(9,6) not null default 1
                     check (allocation_ratio >= 0 and allocation_ratio <= 1),
    start_date       date,
    end_date         date,
    remark           varchar(500),
    created_by       bigint references app_user(id),
    created_at       timestamptz  not null default now(),
    unique (asset_id, project_id)
);

create table depreciation_record (
    id                  bigint generated always as identity primary key,
    asset_id            bigint        not null references asset(id),
    period              char(7)       not null,
    amount              numeric(18,2) not null check (amount <> 0),
    is_opening          boolean       not null default false,
    depreciation_method varchar(32),
    source_type         varchar(20)   not null default 'MANUAL'
                        check (source_type in ('MANUAL', 'EXCEL')),
    status              varchar(20)   not null default 'ACTIVE'
                        check (status in ('ACTIVE', 'VOID')),
    voided_at           timestamptz,
    voided_by           bigint references app_user(id),
    void_reason         varchar(500),
    reversal_of_id      bigint references depreciation_record(id),
    remark              varchar(500),
    created_by          bigint references app_user(id),
    created_at          timestamptz   not null default now(),
    updated_at          timestamptz   not null default now(),
    version             bigint        not null default 0,
    constraint ck_depreciation_reversal
        check (amount > 0 or reversal_of_id is not null or void_reason is not null),
    constraint ck_depreciation_void_fields
        check (status <> 'VOID' or
               (voided_at is not null and voided_by is not null and void_reason is not null)),
    constraint ck_depreciation_void_reverse
        check (status = 'VOID' or (voided_at is null and voided_by is null))
);

-- 同一资产同一期间只允许一条原始正向记录；红冲/更正记录不受此约束
create unique index ux_depreciation_original
    on depreciation_record (asset_id, period)
    where reversal_of_id is null and status = 'ACTIVE' and amount > 0;

create table depreciation_allocation (
    id                     bigint generated always as identity primary key,
    depreciation_record_id bigint        not null references depreciation_record(id),
    project_id             bigint references project(id),   -- 为空 = 未分摊 / 公共
    ratio                  numeric(9,6)  check (ratio is null or (ratio >= 0 and ratio <= 1)),
    amount                 numeric(18,2) not null check (amount <> 0),
    reversal_of_id         bigint references depreciation_allocation(id),
    created_at             timestamptz   not null default now()
);

-- 同一折旧记录同一项目只允许一条原始正向分摊；红冲/更正不受此约束
create unique index ux_depreciation_allocation_original
    on depreciation_allocation (depreciation_record_id, coalesce(project_id, -1))
    where reversal_of_id is null and amount > 0;

create index ix_depreciation_period on depreciation_record (period);
create index ix_depreciation_allocation_project on depreciation_allocation (project_id);

create or replace view v_depreciation_check as
select dr.id as depreciation_record_id,
       dr.amount,
       coalesce(sum(da.amount), 0)::numeric(18,2) as allocation_total
from depreciation_record dr
left join depreciation_allocation da on da.depreciation_record_id = dr.id
where dr.status = 'ACTIVE'
group by dr.id, dr.amount
having dr.amount <> coalesce(sum(da.amount), 0);

-- 仅在“当前时点同时使用”的区间内校验比例合计，避免跨期使用误报
create or replace view v_asset_usage_check as
select asset_id, sum(allocation_ratio) as ratio_total
from asset_usage
where (start_date is null or start_date <= current_date)
  and (end_date is null or end_date >= current_date)
group by asset_id
having sum(allocation_ratio) > 1;

-- ------------------------------------------------------------
-- 成本与成本分摊
-- ------------------------------------------------------------

-- 跨项目分摊头：保留原始金额与分摊规则（BR-16）
create table cost_allocation (
    id               bigint generated always as identity primary key,
    allocation_code  varchar(32)   not null unique,
    cost_category    varchar(64)   not null,
    cost_date        date          not null,
    original_amount  numeric(18,2) not null check (original_amount > 0),
    rule_description text          not null,
    is_opening       boolean       not null default false,
    status           varchar(20)   not null default 'ACTIVE'
                     check (status in ('ACTIVE', 'VOID')),
    voided_at        timestamptz,
    voided_by        bigint references app_user(id),
    void_reason      varchar(500),
    created_by       bigint references app_user(id),
    created_at       timestamptz   not null default now(),
    updated_at       timestamptz   not null default now(),
    constraint ck_cost_allocation_void
        check (status <> 'VOID' or
               (voided_at is not null and voided_by is not null and void_reason is not null))
);

create table cost_record (
    id                 bigint generated always as identity primary key,
    cost_code          varchar(32)   not null unique,
    project_id         bigint references project(id),      -- 为空 = 部门公共费用
    contract_id        bigint references contract(id),
    cost_category      varchar(64)   not null,
    cost_date          date          not null,
    amount             numeric(18,2) not null check (amount <> 0),  -- 负数为红冲
    supplier_id        bigint references counterparty(id),
    description        text,
    source_type        varchar(20)   not null default 'MANUAL'
                       check (source_type in ('MANUAL', 'EXCEL', 'ALLOCATION')),
    is_capitalized     boolean       not null default false,
    asset_id           bigint references asset(id),
    status             varchar(20)   not null default 'ACTIVE'
                       check (status in ('ACTIVE', 'VOID')),
    voided_at          timestamptz,
    voided_by          bigint references app_user(id),
    void_reason        varchar(500),
    reversal_of_id     bigint references cost_record(id),
    is_opening         boolean       not null default false,
    attachment_id      bigint references attachment(id),
    import_batch_id    bigint references import_batch(id),
    cost_allocation_id bigint references cost_allocation(id),
    created_by         bigint references app_user(id),
    created_at         timestamptz   not null default now(),
    updated_at         timestamptz   not null default now(),
    version            bigint        not null default 0,
    constraint ck_cost_reversal
        check (amount > 0 or reversal_of_id is not null or void_reason is not null),
    constraint ck_cost_void_fields
        check (status <> 'VOID' or
               (voided_at is not null and voided_by is not null and void_reason is not null)),
    constraint ck_cost_void_reverse
        check (status = 'VOID' or (voided_at is null and voided_by is null)),
    constraint ck_cost_capitalized_asset
        check (asset_id is null or is_capitalized)
);

-- 分摊头与 ACTIVE 子记录合计校验
create or replace view v_cost_allocation_check as
select ca.id as cost_allocation_id,
       ca.original_amount,
       coalesce(sum(cr.amount) filter (where cr.status = 'ACTIVE'), 0)::numeric(18,2)
           as allocated_total
from cost_allocation ca
left join cost_record cr on cr.cost_allocation_id = ca.id
where ca.status = 'ACTIVE'
group by ca.id, ca.original_amount
having ca.original_amount <> coalesce(sum(cr.amount) filter (where cr.status = 'ACTIVE'), 0)
   and not (
       coalesce(sum(cr.amount) filter (where cr.status = 'ACTIVE'), 0) = 0
       and exists (
           select 1 from cost_record x
           where x.cost_allocation_id = ca.id
             and (x.status = 'VOID' or x.amount < 0)
       )
   );

create index ix_cost_project_date on cost_record (project_id, cost_date);
create index ix_cost_contract on cost_record (contract_id);
create index ix_cost_date on cost_record (cost_date);
create index ix_cost_project_active on cost_record (project_id, cost_date) where status = 'ACTIVE';
create index ix_cost_contract_active on cost_record (contract_id, cost_date) where status = 'ACTIVE';

-- ------------------------------------------------------------
