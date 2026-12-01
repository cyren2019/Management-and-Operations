-- ============================================================
-- 部门经营管理平台 · PostgreSQL 16 结构定义
-- 版本：v1.1（2026-11-30，依据多智能体评审修订）
--
-- v1.1 主要变更：
--   1. 合同主体改为 customer_id / supplier_id，按方向校验恰有一个外部主体（D1）
--   2. 新增合同结算记录 contract_settlement（D2）
--   3. 新增审批记录 approval_record；三类单据补驳回字段（D6）
--   4. 成本增加资本化标记与资产关联，落实 BR-09（P1-7）
--   5. 金额允许负数表示红冲/退款，并增加 reversal_of_id / voided_*（P1-8）
--   6. 折旧以 depreciation_record 为唯一源，补作废路径（D4）
--   7. 预算版本增加 REJECTED；已生效单据增加不可变/禁删约束（P1-5）
--   8. 增加研发/资本扩展档案、项目进度（P1-10）
--   9. 增加项目应付、项目折旧、分配合计、预算合计、折旧合计等校验视图（P1-9）
--  10. 账号增加 auth_version/失败锁定；导入批次增加原文件与期初审核字段（P1-2/3）
--  11. 合同外委来源关联（OUTSOURCE_OF）与分配金额/比例（V9）
--
-- 约定：
--   - 金额 numeric(18,2)，比例 numeric(9,6)，时间 timestamptz（Asia/Shanghai）
--   - 金额允许为负：负数表示对原记录的红冲/退款，必须填写 reversal_of_id 或说明
--   - 合同有效金额不落库，由 v_contract_current_amount 计算
--   - 成本与付款分离；付款状态只在合同/项目层统计（ADR-0004）
--   - 本文件为设计基线，不含 BEGIN/COMMIT；Flyway 每个迁移自行管理事务
-- ============================================================

-- ------------------------------------------------------------
-- 组织、账号与权限
-- ------------------------------------------------------------

create table department (
    id          bigint generated always as identity primary key,
    code        varchar(32)  not null unique,
    name        varchar(100) not null,
    status      varchar(20)  not null default 'ACTIVE'
                check (status in ('ACTIVE', 'DISABLED')),
    created_at  timestamptz  not null default now()
);

create table app_user (
    id                   bigint generated always as identity primary key,
    username             varchar(64)  not null unique,
    password_hash        varchar(100) not null,
    display_name         varchar(100) not null,
    phone                varchar(32),
    email                varchar(128),
    status               varchar(20)  not null default 'ACTIVE'
                         check (status in ('ACTIVE', 'DISABLED')),
    must_change_password boolean      not null default true,
    auth_version         int          not null default 0,
    failed_login_count   int          not null default 0,
    locked_until         timestamptz,
    last_login_at        timestamptz,
    password_updated_at  timestamptz,
    created_at           timestamptz  not null default now(),
    updated_at           timestamptz  not null default now()
);

create table password_history (
    id            bigint generated always as identity primary key,
    user_id       bigint       not null references app_user(id),
    password_hash varchar(100) not null,
    changed_at    timestamptz  not null default now()
);

create index ix_password_history_user on password_history (user_id, changed_at desc);

create table role (
    id          bigint generated always as identity primary key,
    code        varchar(32)  not null unique,
    name        varchar(50)  not null,
    description varchar(200),
    created_at  timestamptz  not null default now()
);

create table user_role (
    user_id bigint not null references app_user(id),
    role_id bigint not null references role(id),
    primary key (user_id, role_id)
);

create table permission (
    id      bigint generated always as identity primary key,
    code    varchar(80)  not null unique,
    name    varchar(100) not null,
    type    varchar(20)  not null check (type in ('MENU', 'ACTION', 'AUDIT')),
    module  varchar(32)  not null,
    sort_no int          not null default 0
);

create table role_permission (
    role_id       bigint not null references role(id),
    permission_id bigint not null references permission(id),
    primary key (role_id, permission_id)
);

-- ------------------------------------------------------------
-- 往来单位（客户 / 供应商统一主数据，ADR-0012）
-- ------------------------------------------------------------

create table counterparty (
    id            bigint generated always as identity primary key,
    code          varchar(32)  not null unique,
    name          varchar(200) not null,
    short_name    varchar(100),
    is_customer   boolean      not null default false,
    is_supplier   boolean      not null default false,
    contact_name  varchar(100),
    contact_phone varchar(32),
    email         varchar(128),
    address       varchar(300),
    tax_no        varchar(64),
    status        varchar(20)  not null default 'ACTIVE'
                  check (status in ('ACTIVE', 'DISABLED')),
    is_opening    boolean      not null default false,
    remark        text,
    created_by    bigint references app_user(id),
    created_at    timestamptz  not null default now(),
    updated_at    timestamptz  not null default now(),
    version       bigint       not null default 0,
    constraint ck_counterparty_role check (is_customer or is_supplier)
);

create index ix_counterparty_name on counterparty (name);

-- ------------------------------------------------------------
-- 附件、导入批次、字典、编号
-- ------------------------------------------------------------

create table attachment (
    id           bigint generated always as identity primary key,
    biz_type     varchar(32)  not null
                 check (biz_type in ('PROJECT', 'CONTRACT', 'CONTRACT_CHANGE', 'SETTLEMENT',
                                     'COST', 'REVENUE', 'CASH', 'BUDGET', 'ASSET',
                                     'RD_DELIVERABLE', 'IMPORT_BATCH')),
    biz_id       bigint       not null,
    file_name    varchar(255) not null,
    storage_key  varchar(500) not null unique,
    content_hash char(64)     not null,
    content_type varchar(100),
    size_bytes   bigint       not null check (size_bytes >= 0),
    uploaded_by  bigint references app_user(id),
    created_at   timestamptz  not null default now(),
    deleted_at   timestamptz
);

create index ix_attachment_biz on attachment (biz_type, biz_id);
create unique index ux_attachment_active
    on attachment (biz_type, biz_id, content_hash)
    where deleted_at is null;

create table import_batch (
    id               bigint generated always as identity primary key,
    batch_no         varchar(40)  not null unique,
    biz_type         varchar(32)  not null,
    template_version varchar(20)  not null,
    file_name        varchar(255) not null,
    storage_key      varchar(500) not null,
    content_hash     char(64)     not null,
    is_opening       boolean      not null default false,
    status           varchar(20)  not null default 'VALIDATING'
                     check (status in ('VALIDATING', 'VALIDATED', 'PENDING_APPROVAL',
                                       'APPROVED', 'IMPORTING', 'COMPLETED', 'PARTIAL',
                                       'FAILED', 'REVOKED')),
    total_rows       int          not null default 0,
    success_rows     int          not null default 0,
    failed_rows      int          not null default 0,
    warning_rows     int          not null default 0,
    error_summary    jsonb,
    created_by       bigint references app_user(id),
    created_at       timestamptz  not null default now(),
    submitted_by     bigint references app_user(id),
    submitted_at     timestamptz,
    confirmed_at     timestamptz,
    approved_by      bigint references app_user(id),
    approved_at      timestamptz,
    revoked_at       timestamptz,
    revoke_reason    varchar(500),
    constraint ck_import_batch_reviewer
        check (approved_by is null or submitted_by is null or approved_by <> submitted_by),
    constraint ck_import_batch_creator
        check (approved_by is null or created_by is null or approved_by <> created_by),
    constraint ck_import_batch_approved_fields
        check (status <> 'APPROVED' or
               (approved_by is not null and approved_at is not null
                and submitted_by is not null and submitted_at is not null
                and approved_by <> submitted_by)),
    constraint ck_import_batch_pending_fields
        check (status <> 'PENDING_APPROVAL' or
               (submitted_by is not null and submitted_at is not null))
);

create table import_row (
    id         bigint generated always as identity primary key,
    batch_id   bigint      not null references import_batch(id),
    row_no     int         not null,
    status     varchar(20) not null check (status in ('SUCCESS', 'FAILED', 'WARNING')),
    biz_id     bigint,
    message    text,
    raw_data   jsonb,
    created_at timestamptz not null default now(),
    unique (batch_id, row_no)
);

-- 导入批次与业务对象的台账：支持所有可导入类型的整批撤销
create table import_object_ledger (
    id         bigint generated always as identity primary key,
    batch_id   bigint      not null references import_batch(id),
    biz_type   varchar(32) not null,
    biz_id     bigint      not null,
    created_at timestamptz not null default now(),
    unique (batch_id, biz_type, biz_id)
);

create index ix_import_ledger_biz on import_object_ledger (biz_type, biz_id);

create table dict_item (
    id        bigint generated always as identity primary key,
    dict_type varchar(50)  not null,
    dict_code varchar(50)  not null,
    dict_name varchar(100) not null,
    sort_no   int          not null default 0,
    enabled   boolean      not null default true,
    remark    varchar(300),
    unique (dict_type, dict_code)
);

create table number_rule (
    id           bigint generated always as identity primary key,
    biz_type     varchar(32)  not null unique,
    prefix       varchar(20)  not null,
    date_pattern varchar(20)  not null default 'YYYY'
                 check (date_pattern in ('YYYY', 'YYYYMM', 'YYYYMMDD')),
    seq_width    int          not null default 4 check (seq_width between 1 and 10),
    enabled      boolean      not null default true,
    updated_at   timestamptz  not null default now(),
    constraint ck_number_rule_length
        check (length(prefix)
               + case date_pattern when 'YYYY' then 4 when 'YYYYMM' then 6 else 8 end
               + seq_width <= 32)
);

create table number_sequence (
    biz_type   varchar(32) not null,
    period     varchar(10) not null,
    last_value bigint      not null default 0,
    primary key (biz_type, period)
);

-- 原子取号：并发下由 UPSERT 行锁保证不重号
create or replace function next_number(p_biz_type varchar, p_period varchar)
returns bigint
language sql as $$
    insert into number_sequence (biz_type, period, last_value)
    values (p_biz_type, p_period, 1)
    on conflict (biz_type, period)
    do update set last_value = number_sequence.last_value + 1
    returning last_value;
$$;

-- ------------------------------------------------------------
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

-- 合同之间的关联：外委来源（外委 → 承揽）与补充协议/关联预留
create table contract_relation (
    id                  bigint generated always as identity primary key,
    contract_id         bigint      not null references contract(id),
    related_contract_id bigint      not null references contract(id),
    relation_type       varchar(20) not null
                        check (relation_type in ('SUPPLEMENT_OF', 'RELATED', 'OUTSOURCE_OF')),
    allocated_amount    numeric(18,2),
    allocated_ratio     numeric(9,6),
    description         varchar(500),
    created_by          bigint references app_user(id),
    created_at          timestamptz not null default now(),
    unique (contract_id, related_contract_id, relation_type),
    constraint ck_contract_relation_self check (contract_id <> related_contract_id),
    constraint ck_contract_relation_amount
        check (allocated_amount is null or allocated_amount >= 0),
    constraint ck_contract_relation_ratio
        check (allocated_ratio is null or (allocated_ratio >= 0 and allocated_ratio <= 1)),
    constraint ck_contract_relation_allocation
        check (relation_type <> 'OUTSOURCE_OF'
               or allocated_amount is not null
               or allocated_ratio is not null)
);

create index ix_contract_relation_related on contract_relation (related_contract_id);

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

-- 未关联承揽合同的外委合同（新建时已禁止；用于存量与导入数据）
create or replace view v_outsource_relation_missing_check as
select c.id as contract_id, c.contract_code, c.contract_name
from contract c
where c.contract_type = 'OUTSOURCE'
  and c.contract_status <> 'TERMINATED'
  and not exists (
      select 1 from contract_relation r
      where r.contract_id = c.id and r.relation_type = 'OUTSOURCE_OF'
  );

-- 外委合同与承揽合同没有共同项目的关联（只警告，不阻断）
create or replace view v_outsource_relation_project_check as
select r.id as relation_id, r.contract_id as outsourcing_contract_id,
       r.related_contract_id as contracting_contract_id
from contract_relation r
where r.relation_type = 'OUTSOURCE_OF'
  and not exists (
      select 1
      from project_contract_relation po
      join project_contract_relation pc on pc.project_id = po.project_id
      where po.contract_id = r.contract_id
        and pc.contract_id = r.related_contract_id
  );

-- 外委分配合计超过外委合同有效金额（触发器兜底之外的安全网）
create or replace view v_contract_relation_allocation_check as
select r.contract_id,
       coalesce(sum(coalesce(r.allocated_amount, r.allocated_ratio * v.current_amount)), 0) as allocated_total,
       v.current_amount
from contract_relation r
join v_contract_current_amount v on v.contract_id = r.contract_id
where r.relation_type = 'OUTSOURCE_OF'
group by r.contract_id, v.current_amount
having coalesce(sum(coalesce(r.allocated_amount, r.allocated_ratio * v.current_amount)), 0) > v.current_amount;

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
-- 更新时间触发器
-- ------------------------------------------------------------

create or replace function trg_set_updated_at() returns trigger
language plpgsql as $$
begin
    new.updated_at = now();
    return new;
end;
$$;

create trigger trg_app_user_updated_at before update on app_user
    for each row execute function trg_set_updated_at();
create trigger trg_counterparty_updated_at before update on counterparty
    for each row execute function trg_set_updated_at();
create trigger trg_project_updated_at before update on project
    for each row execute function trg_set_updated_at();
create trigger trg_rd_project_profile_updated_at before update on rd_project_profile
    for each row execute function trg_set_updated_at();
create trigger trg_capital_project_profile_updated_at before update on capital_project_profile
    for each row execute function trg_set_updated_at();
create trigger trg_contract_updated_at before update on contract
    for each row execute function trg_set_updated_at();
create trigger trg_contract_change_updated_at before update on contract_change
    for each row execute function trg_set_updated_at();
create trigger trg_settlement_updated_at before update on contract_settlement
    for each row execute function trg_set_updated_at();
create trigger trg_budget_version_updated_at before update on budget_version
    for each row execute function trg_set_updated_at();
create trigger trg_cost_record_updated_at before update on cost_record
    for each row execute function trg_set_updated_at();
create trigger trg_revenue_record_updated_at before update on revenue_record
    for each row execute function trg_set_updated_at();
create trigger trg_cash_record_updated_at before update on cash_record
    for each row execute function trg_set_updated_at();
create trigger trg_depreciation_record_updated_at before update on depreciation_record
    for each row execute function trg_set_updated_at();
create trigger trg_rd_deliverable_updated_at before update on rd_deliverable
    for each row execute function trg_set_updated_at();
create trigger trg_asset_updated_at before update on asset
    for each row execute function trg_set_updated_at();
create trigger trg_annual_target_updated_at before update on annual_target
    for each row execute function trg_set_updated_at();
create trigger trg_number_rule_updated_at before update on number_rule
    for each row execute function trg_set_updated_at();

-- 财务台账禁止物理删除（撤销一律走 VOID / 红冲）
create or replace function trg_forbid_delete() returns trigger
language plpgsql as $$
begin
    raise exception 'physical delete forbidden on %; use VOID/reversal', tg_table_name;
end;
$$;

create trigger trg_cost_no_delete before delete on cost_record
    for each row execute function trg_forbid_delete();
create trigger trg_revenue_no_delete before delete on revenue_record
    for each row execute function trg_forbid_delete();
create trigger trg_cash_no_delete before delete on cash_record
    for each row execute function trg_forbid_delete();
create trigger trg_settlement_no_delete before delete on contract_settlement
    for each row execute function trg_forbid_delete();
create trigger trg_depreciation_no_delete before delete on depreciation_record
    for each row execute function trg_forbid_delete();
-- 草稿允许删除；已提交/已生效记录禁止物理删除
create or replace function trg_forbid_delete_non_draft() returns trigger
language plpgsql as $$
begin
    if old.status <> 'DRAFT' then
        raise exception 'physical delete forbidden on % in status %', tg_table_name, old.status;
    end if;
    return old;
end;
$$;

create trigger trg_change_no_delete before delete on contract_change
    for each row execute function trg_forbid_delete_non_draft();
create trigger trg_budget_no_delete before delete on budget_version
    for each row execute function trg_forbid_delete_non_draft();

-- 已生效单据不可变
create or replace function trg_change_immutable() returns trigger
language plpgsql as $$
begin
    if old.status = 'APPROVED' then
        raise exception 'approved contract change is immutable';
    end if;
    return new;
end;
$$;

create trigger trg_change_immutable before update on contract_change
    for each row execute function trg_change_immutable();

create or replace function trg_budget_immutable() returns trigger
language plpgsql as $$
begin
    if old.status in ('APPROVED', 'SUPERSEDED') then
        if new.status is distinct from old.status then
            if not (old.status = 'APPROVED' and new.status = 'SUPERSEDED') then
                raise exception 'budget version % is immutable', old.id;
            end if;
        end if;
        if new.total_amount is distinct from old.total_amount then
            raise exception 'approved budget amount is immutable';
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_budget_immutable before update on budget_version
    for each row execute function trg_budget_immutable();

create or replace function trg_revenue_immutable() returns trigger
language plpgsql as $$
begin
    if old.status = 'VOID' then
        raise exception 'void revenue record is immutable';
    end if;
    if old.confirmation_status = 'CONFIRMED' then
        if new.confirmation_status is distinct from old.confirmation_status then
            raise exception 'confirmed revenue status is immutable';
        end if;
        if new.amount is distinct from old.amount
           or new.project_id is distinct from old.project_id
           or new.contract_id is distinct from old.contract_id
           or new.revenue_date is distinct from old.revenue_date then
            raise exception 'confirmed revenue content is immutable';
        end if;
        if new.status not in ('CONFIRMED', 'VOID') then
            raise exception 'confirmed revenue can only become VOID';
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_revenue_immutable before update on revenue_record
    for each row execute function trg_revenue_immutable();

-- 审批态只能通过 UPDATE 进入，禁止直接 INSERT 生效态（导入必须先落 DRAFT）
create or replace function trg_no_direct_approve() returns trigger
language plpgsql as $$
begin
    if tg_table_name = 'budget_version' then
        if new.status in ('APPROVED', 'SUPERSEDED') then
            raise exception 'cannot insert budget_version directly in APPROVED/SUPERSEDED state';
        end if;
    elsif tg_table_name = 'contract_change' then
        if new.status = 'APPROVED' then
            raise exception 'cannot insert contract_change directly in APPROVED state';
        end if;
    elsif tg_table_name = 'revenue_record' then
        if new.confirmation_status = 'CONFIRMED' then
            raise exception 'cannot insert revenue_record directly in CONFIRMED state';
        end if;
    elsif tg_table_name = 'import_batch' then
        if new.status = 'APPROVED' then
            raise exception 'cannot insert import_batch directly in APPROVED state';
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_budget_no_direct_approve before insert on budget_version
    for each row execute function trg_no_direct_approve();
create trigger trg_change_no_direct_approve before insert on contract_change
    for each row execute function trg_no_direct_approve();
create trigger trg_revenue_no_direct_confirm before insert on revenue_record
    for each row execute function trg_no_direct_approve();
create trigger trg_import_no_direct_approve before insert on import_batch
    for each row execute function trg_no_direct_approve();

-- 已批准预算的明细不可再增删改
create or replace function trg_budget_item_immutable() returns trigger
language plpgsql as $$
declare
    v_status varchar(20);
    v_version_id bigint;
begin
    if tg_op = 'DELETE' then
        v_version_id := old.budget_version_id;
        select status into v_status from budget_version where id = v_version_id;
        if v_status in ('APPROVED', 'SUPERSEDED') then
            raise exception 'budget items of approved version are immutable';
        end if;
        return old;
    elsif tg_op = 'UPDATE' then
        select status into v_status from budget_version where id = old.budget_version_id;
        if v_status in ('APPROVED', 'SUPERSEDED') then
            raise exception 'budget items of approved version are immutable';
        end if;
        v_version_id := new.budget_version_id;
        select status into v_status from budget_version where id = v_version_id;
        if v_status in ('APPROVED', 'SUPERSEDED') then
            raise exception 'budget items of approved version are immutable';
        end if;
        return new;
    else
        v_version_id := new.budget_version_id;
        select status into v_status from budget_version where id = v_version_id;
        if v_status in ('APPROVED', 'SUPERSEDED') then
            raise exception 'budget items of approved version are immutable';
        end if;
        return new;
    end if;
end;
$$;

create trigger trg_budget_item_immutable
    before insert or update or delete on budget_item
    for each row execute function trg_budget_item_immutable();

-- 已作废/已确认台账的通用保护
create or replace function trg_voided_immutable() returns trigger
language plpgsql as $$
begin
    if old.status = 'VOID' then
        raise exception 'voided % is immutable', tg_table_name;
    end if;
    return new;
end;
$$;

create trigger trg_cost_voided before update on cost_record
    for each row execute function trg_voided_immutable();

-- 采购合同已形成资产后，禁止再录非资本化采购成本
create or replace function trg_capitalized_duplicate_guard() returns trigger
language plpgsql as $$
begin
    if new.status = 'ACTIVE'
       and new.is_capitalized = false
       and new.cost_category = 'PURCHASE'
       and new.contract_id is not null
       and new.amount > 0
       and new.reversal_of_id is null
       and exists (
           select 1 from asset a
           where a.source_contract_id = new.contract_id
             and (a.purchase_date is null or new.cost_date >= a.purchase_date)
       ) then
        raise exception 'contract % already has a capitalized asset; purchase cost must be capitalized',
            new.contract_id;
    end if;
    return new;
end;
$$;

-- 仅拦截新增；既有记录由 v_capitalized_duplicate_expense_check 日检
create trigger trg_cost_capitalized_duplicate
    before insert on cost_record
    for each row execute function trg_capitalized_duplicate_guard();

-- 资产先建、费用化成本后补的场景：资产写入时反查重复费用
create or replace function trg_asset_capitalized_guard() returns trigger
language plpgsql as $$
begin
    if new.source_contract_id is not null
       and new.purchase_date is not null
       and exists (
           select 1 from cost_record cr
           where cr.contract_id = new.source_contract_id
             and cr.status = 'ACTIVE'
             and cr.is_capitalized = false
             and cr.cost_category = 'PURCHASE'
             and cr.amount > 0
             and cr.reversal_of_id is null
             and cr.cost_date >= new.purchase_date
       ) then
        raise exception 'contract % has non-capitalized purchase costs after asset purchase date',
            new.source_contract_id;
    end if;
    return new;
end;
$$;

create trigger trg_asset_capitalized_guard
    before insert or update of source_contract_id, purchase_date on asset
    for each row execute function trg_asset_capitalized_guard();
create trigger trg_cash_voided before update on cash_record
    for each row execute function trg_voided_immutable();
create trigger trg_settlement_voided before update on contract_settlement
    for each row execute function trg_voided_immutable();
create trigger trg_depreciation_voided before update on depreciation_record
    for each row execute function trg_voided_immutable();
create trigger trg_cost_allocation_voided before update on cost_allocation
    for each row execute function trg_voided_immutable();
create trigger trg_cost_allocation_no_delete before delete on cost_allocation
    for each row execute function trg_forbid_delete();
create trigger trg_depreciation_allocation_no_delete before delete on depreciation_allocation
    for each row execute function trg_forbid_delete();

-- 审计与审批记录只追加，禁止 UPDATE/DELETE/TRUNCATE
create or replace function trg_forbid_mutation() returns trigger
language plpgsql as $$
begin
    raise exception '% is append-only', tg_table_name;
end;
$$;

create trigger trg_audit_log_immutable before update or delete on audit_log
    for each row execute function trg_forbid_mutation();
create trigger trg_audit_log_no_truncate before truncate on audit_log
    for each statement execute function trg_forbid_mutation();
create trigger trg_approval_immutable before update or delete on approval_record
    for each row execute function trg_forbid_mutation();
create trigger trg_approval_no_truncate before truncate on approval_record
    for each statement execute function trg_forbid_mutation();

-- 财务台账禁止 TRUNCATE（行级禁删触发器不覆盖 TRUNCATE）
create trigger trg_cost_no_truncate before truncate on cost_record
    for each statement execute function trg_forbid_mutation();
create trigger trg_revenue_no_truncate before truncate on revenue_record
    for each statement execute function trg_forbid_mutation();
create trigger trg_cash_no_truncate before truncate on cash_record
    for each statement execute function trg_forbid_mutation();
create trigger trg_settlement_no_truncate before truncate on contract_settlement
    for each statement execute function trg_forbid_mutation();
create trigger trg_depreciation_no_truncate before truncate on depreciation_record
    for each statement execute function trg_forbid_mutation();
create trigger trg_change_no_truncate before truncate on contract_change
    for each statement execute function trg_forbid_mutation();
create trigger trg_budget_no_truncate before truncate on budget_version
    for each statement execute function trg_forbid_mutation();
create trigger trg_budget_item_no_truncate before truncate on budget_item
    for each statement execute function trg_forbid_mutation();
create trigger trg_pcr_no_truncate before truncate on project_contract_relation
    for each statement execute function trg_forbid_mutation();
create trigger trg_depreciation_allocation_no_truncate before truncate on depreciation_allocation
    for each statement execute function trg_forbid_mutation();
create trigger trg_asset_usage_no_truncate before truncate on asset_usage
    for each statement execute function trg_forbid_mutation();
create trigger trg_cost_allocation_no_truncate before truncate on cost_allocation
    for each statement execute function trg_forbid_mutation();

-- 状态迁移白名单
create or replace function trg_project_status_transition() returns trigger
language plpgsql as $$
begin
    if old.project_status is distinct from new.project_status then
        if not (
            (old.project_status = 'PENDING' and new.project_status in ('ACTIVE', 'ARCHIVED')) or
            (old.project_status = 'ACTIVE' and new.project_status in ('SUSPENDED', 'COMPLETED')) or
            (old.project_status = 'SUSPENDED' and new.project_status in ('ACTIVE', 'COMPLETED')) or
            (old.project_status = 'COMPLETED' and new.project_status = 'ARCHIVED') or
            (old.project_status = 'ARCHIVED' and new.project_status = 'COMPLETED')
        ) then
            raise exception 'illegal project status transition % -> %',
                old.project_status, new.project_status;
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_project_status_transition before update on project
    for each row execute function trg_project_status_transition();

create or replace function trg_contract_status_transition() returns trigger
language plpgsql as $$
begin
    if old.contract_status is distinct from new.contract_status then
        if not (
            (old.contract_status = 'DRAFT' and new.contract_status in ('ACTIVE', 'TERMINATED')) or
            (old.contract_status = 'ACTIVE' and new.contract_status in ('SUSPENDED', 'COMPLETED', 'TERMINATED')) or
            (old.contract_status = 'SUSPENDED' and new.contract_status in ('ACTIVE', 'COMPLETED', 'TERMINATED')) or
            (old.contract_status = 'COMPLETED' and new.contract_status = 'TERMINATED')
        ) then
            raise exception 'illegal contract status transition % -> %',
                old.contract_status, new.contract_status;
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_contract_status_transition before update on contract
    for each row execute function trg_contract_status_transition();

create or replace function trg_asset_status_transition() returns trigger
language plpgsql as $$
begin
    if old.usage_status is distinct from new.usage_status then
        if not (
            (old.usage_status = 'IDLE' and new.usage_status in ('IN_USE', 'DISPOSED')) or
            (old.usage_status = 'IN_USE' and new.usage_status in ('IDLE', 'DISPOSED'))
        ) then
            raise exception 'illegal asset status transition % -> %',
                old.usage_status, new.usage_status;
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_asset_status_transition before update on asset
    for each row execute function trg_asset_status_transition();

-- 合同进入 ACTIVE 必须至少关联一个项目（数据库兜底，服务层仍做友好校验）
create or replace function trg_contract_active_requires_project() returns trigger
language plpgsql as $$
begin
    if new.contract_status = 'ACTIVE' then
        if not exists (select 1 from project_contract_relation
                       where contract_id = new.id) then
            raise exception 'contract % cannot be ACTIVE without a project', new.id;
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_contract_active_project before insert or update on contract
    for each row execute function trg_contract_active_requires_project();

-- 合同原额变更：有已批准变更时禁止；无变更时重校验分配合计
create or replace function trg_contract_amount_guard() returns trigger
language plpgsql as $$
declare
    v_current numeric(18,2);
    v_alloc numeric(18,2);
begin
    if new.original_amount is distinct from old.original_amount then
        if exists (select 1 from contract_change
                   where contract_id = new.id and status = 'APPROVED') then
            raise exception 'cannot change original amount after approved changes';
        end if;
        v_current := new.original_amount;
        select coalesce(sum(coalesce(allocated_amount, allocated_ratio * v_current)), 0)
        into v_alloc
        from project_contract_relation where contract_id = new.id;
        if v_alloc > v_current then
            raise exception 'contract % allocation % exceeds new original amount %',
                new.id, v_alloc, v_current;
        end if;
        select coalesce(sum(coalesce(allocated_amount, allocated_ratio * v_current)), 0)
        into v_alloc
        from contract_relation
        where contract_id = new.id and relation_type = 'OUTSOURCE_OF';
        if v_alloc > v_current then
            raise exception 'contract % outsource allocation % exceeds new original amount %',
                new.id, v_alloc, v_current;
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_contract_amount_guard before update on contract
    for each row execute function trg_contract_amount_guard();

-- ACTIVE 合同的最后一条项目关联不可删除
create or replace function trg_pcr_delete_guard() returns trigger
language plpgsql as $$
declare
    v_status varchar(20);
    v_count int;
begin
    select contract_status into v_status from contract where id = old.contract_id;
    select count(*) into v_count from project_contract_relation
    where contract_id = old.contract_id;
    if v_status = 'ACTIVE' and v_count <= 1 then
        raise exception 'cannot remove the last project of ACTIVE contract %', old.contract_id;
    end if;
    return old;
end;
$$;

create trigger trg_pcr_delete_guard before delete on project_contract_relation
    for each row execute function trg_pcr_delete_guard();

-- 通过 UPDATE 改 contract_id 也不能让 ACTIVE 合同失去最后一个项目
create or replace function trg_pcr_update_guard() returns trigger
language plpgsql as $$
declare
    v_status varchar(20);
    v_count int;
begin
    if old.contract_id is distinct from new.contract_id then
        select contract_status into v_status from contract where id = old.contract_id;
        select count(*) into v_count from project_contract_relation
        where contract_id = old.contract_id;
        if v_status = 'ACTIVE' and v_count <= 1 then
            raise exception 'cannot move the last project of ACTIVE contract %', old.contract_id;
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_pcr_update_guard before update on project_contract_relation
    for each row execute function trg_pcr_update_guard();

-- 关联写入后校验分配合计
create or replace function trg_pcr_allocation_guard() returns trigger
language plpgsql as $$
declare
    v_current numeric(18,2);
    v_alloc numeric(18,2);
begin
    select current_amount into v_current
    from v_contract_current_amount where contract_id = new.contract_id;
    select coalesce(sum(coalesce(allocated_amount,
                                 allocated_ratio * v_current)), 0)
    into v_alloc
    from project_contract_relation where contract_id = new.contract_id;
    if v_alloc > v_current then
        raise exception 'contract % allocation % exceeds current amount %',
            new.contract_id, v_alloc, v_current;
    end if;
    return new;
end;
$$;

create trigger trg_pcr_allocation_guard after insert or update on project_contract_relation
    for each row execute function trg_pcr_allocation_guard();

-- 已批准变更金额变化后，校验分配合计（应用层也校验；此处兜底）
create or replace function trg_contract_change_allocation() returns trigger
language plpgsql as $$
declare
    v_current numeric(18,2);
    v_alloc numeric(18,2);
begin
    if new.status = 'APPROVED' then
        select current_amount into v_current
        from v_contract_current_amount where contract_id = new.contract_id;
        if v_current < 0 then
            raise exception 'contract % current amount cannot be negative', new.contract_id;
        end if;
        select coalesce(sum(coalesce(allocated_amount,
                                     allocated_ratio * v_current)), 0)
        into v_alloc
        from project_contract_relation where contract_id = new.contract_id;
        if v_alloc > v_current then
            raise exception 'contract % allocation % exceeds current amount %',
                new.contract_id, v_alloc, v_current;
        end if;
        select coalesce(sum(coalesce(allocated_amount,
                                     allocated_ratio * v_current)), 0)
        into v_alloc
        from contract_relation
        where contract_id = new.contract_id and relation_type = 'OUTSOURCE_OF';
        if v_alloc > v_current then
            raise exception 'contract % outsource allocation % exceeds current amount %',
                new.contract_id, v_alloc, v_current;
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_contract_change_allocation after insert or update on contract_change
    for each row execute function trg_contract_change_allocation();

-- 外委来源关联的方向与合同状态
create or replace function trg_contract_relation_type_guard() returns trigger
language plpgsql as $$
declare
    v_source_type varchar(20);
    v_source_status varchar(20);
    v_target_type varchar(20);
    v_target_status varchar(20);
begin
    if new.relation_type <> 'OUTSOURCE_OF' then
        return new;
    end if;
    select contract_type, contract_status into v_source_type, v_source_status
      from contract where id = new.contract_id;
    select contract_type, contract_status into v_target_type, v_target_status
      from contract where id = new.related_contract_id;
    if v_source_type is null or v_target_type is null then
        raise exception 'contract relation references missing contract';
    end if;
    if v_source_type <> 'OUTSOURCE' then
        raise exception 'contract relation source must be OUTSOURCE';
    end if;
    if v_target_type <> 'SALES' then
        raise exception 'contract relation target must be SALES';
    end if;
    if v_source_status = 'TERMINATED' then
        raise exception 'contract relation source % is TERMINATED', new.contract_id;
    end if;
    if v_target_status = 'TERMINATED' then
        raise exception 'contract relation target % is TERMINATED', new.related_contract_id;
    end if;
    return new;
end;
$$;

create trigger trg_contract_relation_type_guard
    before insert or update on contract_relation
    for each row execute function trg_contract_relation_type_guard();

-- 外委分配合计不得超过外委合同有效金额
create or replace function trg_contract_relation_allocation_guard() returns trigger
language plpgsql as $$
declare
    v_current numeric(18,2);
    v_alloc numeric(18,2);
begin
    if new.relation_type <> 'OUTSOURCE_OF' then
        return new;
    end if;
    select current_amount into v_current
      from v_contract_current_amount where contract_id = new.contract_id;
    select coalesce(sum(coalesce(allocated_amount, allocated_ratio * v_current)), 0)
      into v_alloc
      from contract_relation
     where contract_id = new.contract_id and relation_type = 'OUTSOURCE_OF';
    if v_alloc > v_current then
        raise exception 'contract % outsource allocation % exceeds current amount %',
            new.contract_id, v_alloc, v_current;
    end if;
    return new;
end;
$$;

create trigger trg_contract_relation_allocation_guard
    after insert or update on contract_relation
    for each row execute function trg_contract_relation_allocation_guard();
