-- V12: 外委合同累计付款不得超过合同有效金额（ADR-0024）
-- 累计口径：ACTIVE OUT 流水净额，含期初；作废排除，红冲负数参与。

create or replace function trg_cash_outsource_payment_cap() returns trigger
language plpgsql as $$
declare
    v_type varchar(20);
    v_current numeric(18,2);
    v_paid numeric(18,2);
begin
    if new.direction <> 'OUT' or new.status <> 'ACTIVE' or new.contract_id is null then
        return new;
    end if;
    -- 红冲/负数永远放行，用于纠正超付
    if new.amount < 0 then
        return new;
    end if;

    -- 锁合同行，串行化同一合同的并发付款
    select contract_type into v_type
      from contract
     where id = new.contract_id
       for update;
    if v_type is null or v_type <> 'OUTSOURCE' then
        return new;
    end if;

    select current_amount into v_current
      from v_contract_current_amount
     where contract_id = new.contract_id;

    if tg_op = 'UPDATE' then
        select coalesce(sum(amount), 0) into v_paid
          from cash_record
         where contract_id = new.contract_id
           and direction = 'OUT'
           and status = 'ACTIVE'
           and id <> new.id;
    else
        select coalesce(sum(amount), 0) into v_paid
          from cash_record
         where contract_id = new.contract_id
           and direction = 'OUT'
           and status = 'ACTIVE';
    end if;

    if v_paid + new.amount > coalesce(v_current, 0) then
        raise exception 'outsource contract % payments % exceed current amount %',
            new.contract_id, v_paid + new.amount, coalesce(v_current, 0)
            using errcode = '23514';
    end if;
    return new;
end;
$$;

drop trigger if exists trg_cash_outsource_payment_cap on cash_record;

create trigger trg_cash_outsource_payment_cap
    before insert or update on cash_record
    for each row execute function trg_cash_outsource_payment_cap();

-- 合同变更减额后，已付不得超过新的有效金额
create or replace function trg_contract_change_payment_cap() returns trigger
language plpgsql as $$
declare
    v_type varchar(20);
    v_current numeric(18,2);
    v_paid numeric(18,2);
begin
    if new.status <> 'APPROVED' or old.status = 'APPROVED' then
        return new;
    end if;
    if new.change_type <> 'AMOUNT' or new.change_amount >= 0 then
        return new;
    end if;

    select contract_type into v_type
      from contract
     where id = new.contract_id
       for update;
    if v_type is null or v_type <> 'OUTSOURCE' then
        return new;
    end if;

    select current_amount into v_current
      from v_contract_current_amount
     where contract_id = new.contract_id;
    select coalesce(sum(amount), 0) into v_paid
      from cash_record
     where contract_id = new.contract_id
       and direction = 'OUT'
       and status = 'ACTIVE';

    if v_paid > coalesce(v_current, 0) then
        raise exception 'outsource contract % payments % exceed current amount %',
            new.contract_id, v_paid, coalesce(v_current, 0)
            using errcode = '23514';
    end if;
    return new;
end;
$$;

drop trigger if exists trg_contract_change_payment_cap on contract_change;

create trigger trg_contract_change_payment_cap
    after update on contract_change
    for each row execute function trg_contract_change_payment_cap();

-- 直接下调合同原额时，已付不得超过新原额
create or replace function trg_contract_original_payment_cap() returns trigger
language plpgsql as $$
declare
    v_paid numeric(18,2);
begin
    if new.contract_type = 'OUTSOURCE' and new.original_amount < old.original_amount then
        select coalesce(sum(amount), 0) into v_paid
          from cash_record
         where contract_id = new.id
           and direction = 'OUT'
           and status = 'ACTIVE';
        if v_paid > new.original_amount then
            raise exception 'outsource contract % payments % exceed new original amount %',
                new.id, v_paid, new.original_amount
                using errcode = '23514';
        end if;
    end if;
    return new;
end;
$$;

drop trigger if exists trg_contract_original_payment_cap on contract;

create trigger trg_contract_original_payment_cap
    before update on contract
    for each row execute function trg_contract_original_payment_cap();
