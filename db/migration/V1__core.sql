-- V1: 组织、账号、权限、往来单位、导入、字典、编号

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
