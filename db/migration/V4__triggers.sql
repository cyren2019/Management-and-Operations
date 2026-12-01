-- V4: 更新时间、禁删、不可变、状态迁移与写入守卫触发器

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
    end if;
    return new;
end;
$$;

create trigger trg_contract_change_allocation after insert or update on contract_change
    for each row execute function trg_contract_change_allocation();
