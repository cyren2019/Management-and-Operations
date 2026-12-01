-- V3: 收入、资金、项目视图、研发、资产辅助、年度目标、审批、审计

-- 收入确认与资金流水
-- ------------------------------------------------------------

create table revenue_record (
    id                   bigint generated always as identity primary key,
    revenue_code         varchar(32)   not null unique,
    project_id           bigint        not null references project(id),
    contract_id          bigint        not null references contract(id),
    revenue_date         date          not null,
    amount               numeric(18,2) not null check (amount <> 0),  -- 负数为红冲
    recognition_basis    varchar(20)   not null
                         check (recognition_basis in ('MILESTONE', 'PERCENTAGE',
                                                      'ACCEPTANCE', 'OTHER')),
    completion_percent   numeric(5,2)  check (completion_percent is null or
                                              (completion_percent >= 0 and completion_percent <= 100)),
    confirmation_status  varchar(20)   not null default 'DRAFT'
                         check (confirmation_status in ('DRAFT', 'SUBMITTED',
                                                        'CONFIRMED', 'REJECTED')),
    status               varchar(20)   not null default 'ACTIVE'
                         check (status in ('ACTIVE', 'VOID')),
    voided_at            timestamptz,
    voided_by            bigint references app_user(id),
    void_reason          varchar(500),
    reversal_of_id       bigint references revenue_record(id),
    is_opening           boolean       not null default false,
    description          text,
    attachment_id        bigint references attachment(id),
    import_batch_id      bigint references import_batch(id),
    submitted_by         bigint references app_user(id),
    submitted_at         timestamptz,
    confirmed_by         bigint references app_user(id),
    confirmed_at         timestamptz,
    rejected_by          bigint references app_user(id),
    rejected_at          timestamptz,
    reject_reason        varchar(500),
    created_by           bigint references app_user(id),
    created_at           timestamptz   not null default now(),
    updated_at           timestamptz   not null default now(),
    version              bigint        not null default 0,
    constraint ck_revenue_reviewer
        check (confirmed_by is null or submitted_by is null or confirmed_by <> submitted_by),
    constraint ck_revenue_reversal
        check (amount > 0 or reversal_of_id is not null or void_reason is not null),
    constraint ck_revenue_confirmed_fields
        check (confirmation_status <> 'CONFIRMED' or
               (confirmed_by is not null and confirmed_at is not null
                and submitted_by is not null and submitted_at is not null
                and confirmed_by <> submitted_by)),
    constraint ck_revenue_submitted_fields
        check (confirmation_status <> 'SUBMITTED' or
               (submitted_by is not null and submitted_at is not null)),
    constraint ck_revenue_rejected_fields
        check (confirmation_status <> 'REJECTED' or
               (rejected_by is not null and rejected_at is not null and reject_reason is not null)),
    constraint ck_revenue_void_fields
        check (status <> 'VOID' or
               (voided_at is not null and voided_by is not null and void_reason is not null)),
    constraint ck_revenue_void_reverse
        check (status = 'VOID' or (voided_at is null and voided_by is null))
);

create index ix_revenue_project on revenue_record (project_id, confirmation_status);
create index ix_revenue_contract on revenue_record (contract_id, confirmation_status);
create index ix_revenue_date on revenue_record (revenue_date);
create index ix_revenue_contract_conf
    on revenue_record (contract_id, confirmation_status, revenue_date)
    where status = 'ACTIVE';

create table cash_record (
    id              bigint generated always as identity primary key,
    cash_code       varchar(32)   not null unique,
    direction       varchar(3)    not null check (direction in ('IN', 'OUT')),
    cash_type       varchar(20)   not null
                    check (cash_type in ('CONTRACT', 'ASSET_PURCHASE', 'OPERATING', 'OTHER')),
    project_id      bigint references project(id),
    contract_id     bigint references contract(id),
    counterparty_id bigint references counterparty(id),
    milestone_id    bigint references contract_milestone(id),
    amount          numeric(18,2) not null check (amount <> 0),  -- 负数为退款/红冲
    transaction_date date         not null,
    payment_method  varchar(32),
    status          varchar(20)   not null default 'ACTIVE'
                    check (status in ('ACTIVE', 'VOID')),
    voided_at       timestamptz,
    voided_by       bigint references app_user(id),
    void_reason     varchar(500),
    reversal_of_id  bigint references cash_record(id),
    is_opening      boolean       not null default false,
    description     text,
    attachment_id   bigint references attachment(id),
    import_batch_id bigint references import_batch(id),
    created_by      bigint references app_user(id),
    created_at      timestamptz   not null default now(),
    updated_at      timestamptz   not null default now(),
    version         bigint        not null default 0,
    constraint ck_cash_reversal
        check (amount > 0 or reversal_of_id is not null or void_reason is not null),
    constraint ck_cash_void_fields
        check (status <> 'VOID' or
               (voided_at is not null and voided_by is not null and void_reason is not null)),
    constraint ck_cash_void_reverse
        check (status = 'VOID' or (voided_at is null and voided_by is null))
);

create index ix_cash_project_date on cash_record (project_id, transaction_date);
create index ix_cash_contract on cash_record (contract_id);
create index ix_cash_direction_date on cash_record (direction, transaction_date);
create index ix_cash_contract_dir
    on cash_record (contract_id, direction, transaction_date)
    where status = 'ACTIVE';

-- 应收 / 预收（按合同，允许负数为红冲/退款）
-- 注意：收入与回款必须先分别聚合，否则一对多连接会交叉放大
create or replace view v_contract_receivable as
with r as (
    select contract_id,
           coalesce(sum(amount) filter (where confirmation_status = 'CONFIRMED'
                                          and status = 'ACTIVE'), 0)::numeric(18,2)
               as confirmed_revenue,
           coalesce(sum(amount) filter (where confirmation_status = 'CONFIRMED'
                                          and status = 'ACTIVE' and is_opening), 0)::numeric(18,2)
               as opening_confirmed_revenue
    from revenue_record
    group by contract_id
),
x as (
    select contract_id,
           coalesce(sum(amount) filter (where status = 'ACTIVE'), 0)::numeric(18,2)
               as receipts,
           coalesce(sum(amount) filter (where status = 'ACTIVE' and is_opening), 0)::numeric(18,2)
               as opening_receipts
    from cash_record
    where direction = 'IN'
    group by contract_id
)
select c.id as contract_id,
       coalesce(r.confirmed_revenue, 0)::numeric(18,2) as confirmed_revenue,
       coalesce(r.opening_confirmed_revenue, 0)::numeric(18,2) as opening_confirmed_revenue,
       coalesce(x.receipts, 0)::numeric(18,2) as receipts,
       coalesce(x.opening_receipts, 0)::numeric(18,2) as opening_receipts,
       greatest(coalesce(r.confirmed_revenue, 0) - coalesce(x.receipts, 0), 0)::numeric(18,2)
           as receivable_balance,
       greatest(coalesce(x.receipts, 0) - coalesce(r.confirmed_revenue, 0), 0)::numeric(18,2)
           as advance_balance
from contract c
left join r on r.contract_id = c.id
left join x on x.contract_id = c.id;

-- 应付 / 预付（合同级：关联成本 - 合同付款，允许负数为红冲/退款）
create or replace view v_contract_payable as
with cst as (
    select contract_id,
           coalesce(sum(amount) filter (where status = 'ACTIVE'), 0)::numeric(18,2)
               as cost_amount,
           coalesce(sum(amount) filter (where status = 'ACTIVE' and is_opening), 0)::numeric(18,2)
               as opening_cost_amount
    from cost_record
    where contract_id is not null
    group by contract_id
),
pay as (
    select contract_id,
           coalesce(sum(amount) filter (where status = 'ACTIVE'), 0)::numeric(18,2)
               as paid_amount,
           coalesce(sum(amount) filter (where status = 'ACTIVE' and is_opening), 0)::numeric(18,2)
               as opening_paid_amount
    from cash_record
    where direction = 'OUT' and contract_id is not null
    group by contract_id
)
select c.id as contract_id,
       coalesce(cst.cost_amount, 0)::numeric(18,2) as cost_amount,
       coalesce(cst.opening_cost_amount, 0)::numeric(18,2) as opening_cost_amount,
       coalesce(pay.paid_amount, 0)::numeric(18,2) as paid_amount,
       coalesce(pay.opening_paid_amount, 0)::numeric(18,2) as opening_paid_amount,
       greatest(coalesce(cst.cost_amount, 0) - coalesce(pay.paid_amount, 0), 0)::numeric(18,2)
           as payable_balance,
       greatest(coalesce(pay.paid_amount, 0) - coalesce(cst.cost_amount, 0), 0)::numeric(18,2)
           as prepaid_balance
from contract c
left join cst on cst.contract_id = c.id
left join pay on pay.contract_id = c.id;

-- 历史时点应收/应付函数：F03–F06 与 F07 的期初逾期使用
create or replace function fn_contract_receivable(p_as_of date)
returns table (
    contract_id bigint,
    confirmed_revenue numeric(18,2),
    opening_confirmed_revenue numeric(18,2),
    receipts numeric(18,2),
    opening_receipts numeric(18,2),
    receivable_balance numeric(18,2),
    advance_balance numeric(18,2)
)
language sql stable as $$
with r as (
    select contract_id,
           coalesce(sum(amount) filter (where confirmation_status = 'CONFIRMED'), 0)::numeric(18,2)
               as confirmed_revenue,
           coalesce(sum(amount) filter (where confirmation_status = 'CONFIRMED' and is_opening), 0)::numeric(18,2)
               as opening_confirmed_revenue
    from revenue_record
    where revenue_date <= p_as_of
      and (confirmed_at is null or confirmed_at::date <= p_as_of)
      -- 当时有效：当前 ACTIVE，或当前 VOID 但作废发生在 asOf 之后
      and (status = 'ACTIVE' or (status = 'VOID' and voided_at::date > p_as_of))
    group by contract_id
),
x as (
    select contract_id,
           coalesce(sum(amount), 0)::numeric(18,2) as receipts,
           coalesce(sum(amount) filter (where is_opening), 0)::numeric(18,2) as opening_receipts
    from cash_record
    where direction = 'IN'
      and transaction_date <= p_as_of
      and (status = 'ACTIVE' or (status = 'VOID' and voided_at::date > p_as_of))
    group by contract_id
)
select c.id,
       coalesce(r.confirmed_revenue, 0)::numeric(18,2),
       coalesce(r.opening_confirmed_revenue, 0)::numeric(18,2),
       coalesce(x.receipts, 0)::numeric(18,2),
       coalesce(x.opening_receipts, 0)::numeric(18,2),
       greatest(coalesce(r.confirmed_revenue, 0) - coalesce(x.receipts, 0), 0)::numeric(18,2),
       greatest(coalesce(x.receipts, 0) - coalesce(r.confirmed_revenue, 0), 0)::numeric(18,2)
from contract c
left join r on r.contract_id = c.id
left join x on x.contract_id = c.id;
$$;

create or replace function fn_contract_payable(p_as_of date)
returns table (
    contract_id bigint,
    cost_amount numeric(18,2),
    opening_cost_amount numeric(18,2),
    paid_amount numeric(18,2),
    opening_paid_amount numeric(18,2),
    payable_balance numeric(18,2),
    prepaid_balance numeric(18,2)
)
language sql stable as $$
with cst as (
    select contract_id,
           coalesce(sum(amount), 0)::numeric(18,2) as cost_amount,
           coalesce(sum(amount) filter (where is_opening), 0)::numeric(18,2) as opening_cost_amount
    from cost_record
    where contract_id is not null
      and cost_date <= p_as_of
      and (status = 'ACTIVE' or (status = 'VOID' and voided_at::date > p_as_of))
    group by contract_id
),
pay as (
    select contract_id,
           coalesce(sum(amount), 0)::numeric(18,2) as paid_amount,
           coalesce(sum(amount) filter (where is_opening), 0)::numeric(18,2) as opening_paid_amount
    from cash_record
    where direction = 'OUT' and contract_id is not null
      and transaction_date <= p_as_of
      and (status = 'ACTIVE' or (status = 'VOID' and voided_at::date > p_as_of))
    group by contract_id
)
select c.id,
       coalesce(cst.cost_amount, 0)::numeric(18,2),
       coalesce(cst.opening_cost_amount, 0)::numeric(18,2),
       coalesce(pay.paid_amount, 0)::numeric(18,2),
       coalesce(pay.opening_paid_amount, 0)::numeric(18,2),
       greatest(coalesce(cst.cost_amount, 0) - coalesce(pay.paid_amount, 0), 0)::numeric(18,2),
       greatest(coalesce(pay.paid_amount, 0) - coalesce(cst.cost_amount, 0), 0)::numeric(18,2)
from contract c
left join cst on cst.contract_id = c.id
left join pay on pay.contract_id = c.id;
$$;

-- 当前时点视图：统一包装 asOf 函数，避免两套逻辑漂移
-- 显式列出列并保留 numeric(18,2) typmod，否则 CREATE OR REPLACE VIEW 会因列类型不一致失败
create or replace view v_contract_receivable as
select contract_id,
       confirmed_revenue::numeric(18,2) as confirmed_revenue,
       opening_confirmed_revenue::numeric(18,2) as opening_confirmed_revenue,
       receipts::numeric(18,2) as receipts,
       opening_receipts::numeric(18,2) as opening_receipts,
       receivable_balance::numeric(18,2) as receivable_balance,
       advance_balance::numeric(18,2) as advance_balance
from fn_contract_receivable(current_date);

create or replace view v_contract_payable as
select contract_id,
       cost_amount::numeric(18,2) as cost_amount,
       opening_cost_amount::numeric(18,2) as opening_cost_amount,
       paid_amount::numeric(18,2) as paid_amount,
       opening_paid_amount::numeric(18,2) as opening_paid_amount,
       payable_balance::numeric(18,2) as payable_balance,
       prepaid_balance::numeric(18,2) as prepaid_balance
from fn_contract_payable(current_date);

-- 项目级应收 / 预收（按 project_id 归属；多项目合同缺 project_id 由日检告警）
create or replace view v_project_receivable as
select p.id as project_id,
       coalesce(r.confirmed_revenue, 0)::numeric(18,2) as confirmed_revenue,
       coalesce(x.receipts, 0)::numeric(18,2) as receipts,
       greatest(coalesce(r.confirmed_revenue, 0) - coalesce(x.receipts, 0), 0)::numeric(18,2)
           as receivable_balance,
       greatest(coalesce(x.receipts, 0) - coalesce(r.confirmed_revenue, 0), 0)::numeric(18,2)
           as advance_balance
from project p
left join (
    select project_id, sum(amount) as confirmed_revenue
    from revenue_record
    where project_id is not null and confirmation_status = 'CONFIRMED' and status = 'ACTIVE'
      and revenue_date <= current_date
    group by project_id
) r on r.project_id = p.id
left join (
    select project_id, sum(amount) as receipts
    from cash_record
    where project_id is not null and direction = 'IN' and status = 'ACTIVE'
      and transaction_date <= current_date
    group by project_id
) x on x.project_id = p.id;

-- 项目级应付（费用化成本与合同付款；资本化采购另行归入资本投入）
create or replace view v_project_payable as
select p.id as project_id,
       coalesce(c.cost_amount, 0)::numeric(18,2) as cost_amount,
       coalesce(c.opening_cost_amount, 0)::numeric(18,2) as opening_cost_amount,
       coalesce(x.paid_amount, 0)::numeric(18,2) as paid_amount,
       coalesce(x.opening_paid_amount, 0)::numeric(18,2) as opening_paid_amount,
       greatest(coalesce(c.cost_amount, 0) - coalesce(x.paid_amount, 0), 0)::numeric(18,2)
           as payable_balance,
       greatest(coalesce(x.paid_amount, 0) - coalesce(c.cost_amount, 0), 0)::numeric(18,2)
           as prepaid_balance
from project p
left join (
    select project_id,
           coalesce(sum(amount) filter (where status = 'ACTIVE'), 0) as cost_amount,
           coalesce(sum(amount) filter (where status = 'ACTIVE' and is_opening), 0) as opening_cost_amount
    from cost_record
    where project_id is not null and is_capitalized = false
      and cost_date <= current_date
    group by project_id
) c on c.project_id = p.id
left join (
    select project_id,
           coalesce(sum(amount) filter (where status = 'ACTIVE'), 0) as paid_amount,
           coalesce(sum(amount) filter (where status = 'ACTIVE' and is_opening), 0) as opening_paid_amount
    from cash_record
    where project_id is not null and direction = 'OUT'
      and cash_type = 'CONTRACT' and status = 'ACTIVE'
      and transaction_date <= current_date
    group by project_id
) x on x.project_id = p.id;

-- 项目折旧（仅 ACTIVE 折旧记录）
create or replace view v_project_depreciation as
select da.project_id,
       coalesce(sum(da.amount), 0)::numeric(18,2) as depreciation_amount
from depreciation_allocation da
join depreciation_record dr on dr.id = da.depreciation_record_id
where da.project_id is not null and dr.status = 'ACTIVE'
group by da.project_id;

-- 项目成本 = 成本记录 + 分摊折旧（指标层口径）
create or replace view v_project_cost as
select p.id as project_id,
       coalesce(c.cost_amount, 0)::numeric(18,2) as cost_amount,
       coalesce(d.depreciation_amount, 0)::numeric(18,2) as depreciation_amount,
       (coalesce(c.cost_amount, 0) + coalesce(d.depreciation_amount, 0))::numeric(18,2)
           as total_cost
from project p
left join (
    select project_id, sum(amount) as cost_amount
    from cost_record
    where project_id is not null and status = 'ACTIVE' and is_capitalized = false
    group by project_id
) c on c.project_id = p.id
left join v_project_depreciation d on d.project_id = p.id;

-- ------------------------------------------------------------
-- 数据质量检查视图（依赖成本/收入/资金表，必须放在所有表之后）
-- ------------------------------------------------------------

-- 多项目合同的收付款必须归属项目；缺失时项目应收/应付不完整
create or replace view v_cash_missing_project_check as
select c.id as cash_id, c.contract_id, c.transaction_date, c.amount
from cash_record c
join (
    select contract_id, count(*) as cnt
    from project_contract_relation
    group by contract_id
) r on r.contract_id = c.contract_id
where c.project_id is null and c.contract_id is not null
  and c.status = 'ACTIVE' and r.cnt > 1;

-- 成本/收入的项目-合同组合必须存在于关联表
create or replace view v_cost_relation_check as
select cr.id as cost_id, cr.project_id, cr.contract_id
from cost_record cr
where cr.project_id is not null and cr.contract_id is not null
  and cr.status = 'ACTIVE'
  and not exists (
      select 1 from project_contract_relation p
      where p.project_id = cr.project_id and p.contract_id = cr.contract_id
  );

create or replace view v_revenue_relation_check as
select r.id as revenue_id, r.project_id, r.contract_id
from revenue_record r
where r.status = 'ACTIVE'
  and not exists (
      select 1 from project_contract_relation p
      where p.project_id = r.project_id and p.contract_id = r.contract_id
  );

-- 资金流水关联的履约节点必须属于同一合同
create or replace view v_milestone_contract_check as
select c.id as cash_id, c.contract_id, c.milestone_id, m.contract_id as milestone_contract_id
from cash_record c
join contract_milestone m on m.id = c.milestone_id
where c.contract_id is not null and m.contract_id <> c.contract_id;

-- 折旧分摊的项目必须是资产的使用项目
create or replace view v_asset_usage_allocation_check as
select da.id as allocation_id, dr.asset_id, da.project_id
from depreciation_allocation da
join depreciation_record dr on dr.id = da.depreciation_record_id
where da.project_id is not null and dr.status = 'ACTIVE'
  and not exists (
      select 1 from asset_usage au
      where au.asset_id = dr.asset_id and au.project_id = da.project_id
  );

-- 资本化成本必须关联资产；非资本化成本不得关联资产（数据库 CHECK 兜底）
create or replace view v_capitalized_cost_check as
select cr.id as cost_id, cr.contract_id, cr.asset_id, cr.is_capitalized,
       'CAPITALIZED_WITHOUT_ASSET' as issue
from cost_record cr
where cr.status = 'ACTIVE'
  and cr.is_capitalized = true
  and cr.asset_id is null
union all
select cr.id, cr.contract_id, cr.asset_id, cr.is_capitalized,
       'ASSET_WITHOUT_CAPITAL_PROJECT' as issue
from cost_record cr
join asset a on a.id = cr.asset_id
where cr.status = 'ACTIVE' and cr.is_capitalized = true
  and a.capital_project_id is null;

-- 同一采购合同形成资产后，不得再录非资本化采购成本（P1-7）
-- 只检查正向、非红冲、资产购置日之后的记录，避免误报合法红冲与历史成本
create or replace view v_capitalized_duplicate_expense_check as
select cr.id as cost_id, cr.contract_id, a.id as asset_id, cr.amount, cr.cost_date
from cost_record cr
join asset a on a.source_contract_id = cr.contract_id
where cr.status = 'ACTIVE'
  and cr.is_capitalized = false
  and cr.cost_category = 'PURCHASE'
  and cr.amount > 0
  and cr.reversal_of_id is null
  and (a.purchase_date is null or cr.cost_date >= a.purchase_date);

-- ------------------------------------------------------------
-- 工时与人工成本辅助
-- ------------------------------------------------------------

create table labor_rate (
    id             bigint generated always as identity primary key,
    user_id        bigint references app_user(id),
    rate_name      varchar(100),
    hourly_rate    numeric(18,2) not null check (hourly_rate >= 0),
    effective_from date          not null,
    effective_to   date,
    created_at     timestamptz   not null default now(),
    constraint ck_labor_rate_target check (user_id is not null or rate_name is not null),
    constraint ck_labor_rate_dates
        check (effective_to is null or effective_to >= effective_from)
);

create table labor_hour (
    id          bigint generated always as identity primary key,
    user_id     bigint       not null references app_user(id),
    project_id  bigint       not null references project(id),
    work_date   date         not null,
    hours       numeric(6,2) not null check (hours > 0 and hours <= 24),
    description varchar(500),
    created_by  bigint references app_user(id),
    created_at  timestamptz  not null default now()
);

create index ix_labor_hour_project_date on labor_hour (project_id, work_date);
create index ix_labor_hour_user_date on labor_hour (user_id, work_date);

-- ------------------------------------------------------------
-- 研发成果
-- ------------------------------------------------------------

create table rd_deliverable (
    id               bigint generated always as identity primary key,
    deliverable_code varchar(32)  not null unique,
    deliverable_name varchar(200) not null,
    deliverable_type varchar(64),
    project_id       bigint       not null references project(id),
    description      text,
    completed_date   date,
    attachment_id    bigint references attachment(id),
    created_by       bigint references app_user(id),
    created_at       timestamptz  not null default now(),
    updated_at       timestamptz  not null default now(),
    version          bigint       not null default 0
);

create index ix_rd_deliverable_project on rd_deliverable (project_id);

create table rd_deliverable_application (
    id                 bigint generated always as identity primary key,
    deliverable_id     bigint      not null references rd_deliverable(id),
    project_id         bigint      not null references project(id),
    application_status varchar(20) not null default 'APPLIED'
                       check (application_status in ('APPLIED', 'PLANNED')),
    applied_date       date,
    remark             varchar(500),
    created_by         bigint references app_user(id),
    created_at         timestamptz not null default now(),
    unique (deliverable_id, project_id)
);

create index ix_rd_application_project on rd_deliverable_application (project_id);

-- ------------------------------------------------------------
-- 年度经营目标
-- ------------------------------------------------------------

create table annual_target (
    id                  bigint generated always as identity primary key,
    department_id       bigint        not null references department(id),
    year                int           not null check (year between 2000 and 2100),
    new_contract_target numeric(18,2) check (new_contract_target >= 0),
    revenue_target      numeric(18,2) check (revenue_target >= 0),
    profit_target       numeric(18,2) check (profit_target >= 0),
    collection_target   numeric(18,2) check (collection_target >= 0),
    created_by          bigint references app_user(id),
    updated_by          bigint references app_user(id),
    created_at          timestamptz   not null default now(),
    updated_at          timestamptz   not null default now(),
    version             bigint        not null default 0,
    unique (department_id, year)
);

-- ------------------------------------------------------------
-- 审批记录（D6）
-- ------------------------------------------------------------

create table approval_record (
    id         bigint generated always as identity primary key,
    doc_type   varchar(32) not null
               check (doc_type in ('CONTRACT_CHANGE', 'BUDGET_VERSION',
                                   'REVENUE_RECORD', 'IMPORT_BATCH', 'SETTLEMENT')),
    doc_id     bigint      not null,
    action     varchar(20) not null
               check (action in ('SUBMIT', 'APPROVE', 'REJECT', 'VOID')),
    actor_id   bigint      not null references app_user(id),
    acted_at   timestamptz not null default now(),
    reason     varchar(500),
    snapshot   jsonb,
    created_at timestamptz not null default now()
);

create index ix_approval_doc on approval_record (doc_type, doc_id, acted_at);
create index ix_approval_actor on approval_record (actor_id, acted_at);

-- ------------------------------------------------------------
-- 审计日志（只追加）
-- ------------------------------------------------------------

create table audit_log (
    id          bigint generated always as identity primary key,
    user_id     bigint,
    username    varchar(64),
    action      varchar(32)  not null,
    biz_type    varchar(32),
    biz_id      bigint,
    before_data jsonb,
    after_data  jsonb,
    ip          varchar(64),
    user_agent  varchar(500),
    created_at  timestamptz  not null default now()
);

create index ix_audit_biz on audit_log (biz_type, biz_id);
create index ix_audit_user_time on audit_log (user_id, created_at);
create index ix_audit_time on audit_log (created_at);

-- ------------------------------------------------------------
