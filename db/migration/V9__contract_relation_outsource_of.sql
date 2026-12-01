-- V9: 合同之间的外委来源关联
-- 复用 V2 的 contract_relation 表：外委合同（OUTSOURCE）→ 承揽合同（SALES）。

alter table contract_relation
    drop constraint if exists contract_relation_relation_type_check;

alter table contract_relation
    add constraint contract_relation_relation_type_check
        check (relation_type in ('SUPPLEMENT_OF', 'RELATED', 'OUTSOURCE_OF'));

alter table contract_relation
    add column allocated_amount numeric(18,2),
    add column allocated_ratio numeric(9,6);

alter table contract_relation
    add constraint ck_contract_relation_amount
        check (allocated_amount is null or allocated_amount >= 0),
    add constraint ck_contract_relation_ratio
        check (allocated_ratio is null or (allocated_ratio >= 0 and allocated_ratio <= 1)),
    add constraint ck_contract_relation_allocation
        check (relation_type <> 'OUTSOURCE_OF'
               or allocated_amount is not null
               or allocated_ratio is not null);

create index ix_contract_relation_related on contract_relation (related_contract_id);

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

-- 外委合同原额变更时同时校验外委分配合计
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

-- 外委合同变更审批后同时校验外委分配合计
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
