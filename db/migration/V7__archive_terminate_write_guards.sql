-- V7: 归档/终止后的业务写入守卫
-- 规则：
--   - 归档项目：禁止新增成员/关系/预测/进度/预算/正数成本/收入/折旧分摊；
--     合同收付款（cash_type='CONTRACT' 且带合同）作为唯一例外。
--   - 终止合同：禁止新增变更、正数成本、收入、结算；合同收付款仍允许。
--   - 红冲（负数且带 reversal_of_id/说明）不拦截。

create or replace function trg_project_member_guard() returns trigger
language plpgsql as $$
declare v_status varchar(20);
begin
    select project_status into v_status from project where id = new.project_id;
    if v_status = 'ARCHIVED' then
        raise exception 'cannot add member to archived project %', new.project_id;
    end if;
    return new;
end;
$$;

create trigger trg_project_member_guard before insert or update on project_member
    for each row execute function trg_project_member_guard();

create or replace function trg_project_relation_guard() returns trigger
language plpgsql as $$
declare v_status varchar(20);
begin
    select project_status into v_status from project where id = new.project_id;
    if v_status = 'ARCHIVED' then
        raise exception 'cannot relate archived project %', new.project_id;
    end if;
    select project_status into v_status from project where id = new.related_project_id;
    if v_status = 'ARCHIVED' then
        raise exception 'cannot relate archived project %', new.related_project_id;
    end if;
    return new;
end;
$$;

create trigger trg_project_relation_guard before insert or update on project_relation
    for each row execute function trg_project_relation_guard();

create or replace function trg_project_forecast_guard() returns trigger
language plpgsql as $$
declare v_status varchar(20);
begin
    select project_status into v_status from project where id = new.project_id;
    if v_status = 'ARCHIVED' then
        raise exception 'cannot add forecast to archived project %', new.project_id;
    end if;
    return new;
end;
$$;

create trigger trg_project_forecast_guard before insert or update on project_forecast
    for each row execute function trg_project_forecast_guard();

create or replace function trg_project_progress_guard() returns trigger
language plpgsql as $$
declare v_status varchar(20);
begin
    select project_status into v_status from project where id = new.project_id;
    if v_status = 'ARCHIVED' then
        raise exception 'cannot add progress to archived project %', new.project_id;
    end if;
    return new;
end;
$$;

create trigger trg_project_progress_guard before insert or update on project_progress
    for each row execute function trg_project_progress_guard();

create or replace function trg_budget_parent_guard() returns trigger
language plpgsql as $$
declare v_status varchar(20);
begin
    select project_status into v_status from project where id = new.project_id;
    if v_status = 'ARCHIVED' then
        raise exception 'cannot write budget for archived project %', new.project_id;
    end if;
    return new;
end;
$$;

create trigger trg_budget_parent_guard before insert or update on budget_version
    for each row execute function trg_budget_parent_guard();

create or replace function trg_contract_change_parent_guard() returns trigger
language plpgsql as $$
declare v_status varchar(20);
begin
    select contract_status into v_status from contract where id = new.contract_id;
    if v_status = 'TERMINATED' then
        raise exception 'cannot add change to terminated contract %', new.contract_id;
    end if;
    return new;
end;
$$;

create trigger trg_contract_change_parent_guard before insert or update on contract_change
    for each row execute function trg_contract_change_parent_guard();

create or replace function trg_cost_parent_guard() returns trigger
language plpgsql as $$
declare v_status varchar(20);
begin
    if new.status = 'ACTIVE' and new.amount > 0 and new.reversal_of_id is null then
        if new.project_id is not null then
            select project_status into v_status from project where id = new.project_id;
            if v_status = 'ARCHIVED' then
                raise exception 'cannot add cost to archived project %', new.project_id;
            end if;
        end if;
        if new.contract_id is not null then
            select contract_status into v_status from contract where id = new.contract_id;
            if v_status = 'TERMINATED' then
                raise exception 'cannot add cost to terminated contract %', new.contract_id;
            end if;
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_cost_parent_guard before insert or update on cost_record
    for each row execute function trg_cost_parent_guard();

create or replace function trg_revenue_parent_guard() returns trigger
language plpgsql as $$
declare v_status varchar(20);
begin
    if new.status = 'ACTIVE' and new.amount > 0 and new.reversal_of_id is null then
        select project_status into v_status from project where id = new.project_id;
        if v_status = 'ARCHIVED' then
            raise exception 'cannot add revenue to archived project %', new.project_id;
        end if;
        select contract_status into v_status from contract where id = new.contract_id;
        if v_status = 'TERMINATED' then
            raise exception 'cannot add revenue to terminated contract %', new.contract_id;
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_revenue_parent_guard before insert or update on revenue_record
    for each row execute function trg_revenue_parent_guard();

create or replace function trg_settlement_parent_guard() returns trigger
language plpgsql as $$
declare v_status varchar(20);
begin
    if new.status = 'ACTIVE' and new.amount > 0 and new.reversal_of_id is null then
        select contract_status into v_status from contract where id = new.contract_id;
        if v_status = 'TERMINATED' then
            raise exception 'cannot add settlement to terminated contract %', new.contract_id;
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_settlement_parent_guard before insert or update on contract_settlement
    for each row execute function trg_settlement_parent_guard();

create or replace function trg_cash_parent_guard() returns trigger
language plpgsql as $$
declare v_status varchar(20);
begin
    if new.status = 'ACTIVE' and new.amount > 0 and new.reversal_of_id is null then
        if new.project_id is not null then
            select project_status into v_status from project where id = new.project_id;
            if v_status = 'ARCHIVED' then
                -- 归档后仅允许带合同的收付款作为财务例外
                if new.cash_type <> 'CONTRACT' or new.contract_id is null then
                    raise exception 'archived project % only allows contract cash', new.project_id;
                end if;
            end if;
        end if;
        if new.contract_id is not null then
            select contract_status into v_status from contract where id = new.contract_id;
            if v_status = 'TERMINATED' and new.cash_type <> 'CONTRACT' then
                raise exception 'terminated contract % only allows contract cash', new.contract_id;
            end if;
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_cash_parent_guard before insert or update on cash_record
    for each row execute function trg_cash_parent_guard();

create or replace function trg_depreciation_allocation_guard() returns trigger
language plpgsql as $$
declare v_status varchar(20);
begin
    if new.amount > 0 and new.reversal_of_id is null and new.project_id is not null then
        select project_status into v_status from project where id = new.project_id;
        if v_status = 'ARCHIVED' then
            raise exception 'cannot allocate depreciation to archived project %', new.project_id;
        end if;
    end if;
    return new;
end;
$$;

create trigger trg_depreciation_allocation_guard
    before insert or update on depreciation_allocation
    for each row execute function trg_depreciation_allocation_guard();
