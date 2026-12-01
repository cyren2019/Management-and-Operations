begin;

-- 基础数据
insert into app_user (username, password_hash, display_name) values
    ('u1', 'x', '提交人'), ('u2', 'x', '审核人');

insert into counterparty (code, name, is_customer) values ('K1', '客户A', true);
insert into counterparty (code, name, is_supplier) values ('S1', '供应商B', true);

insert into project (project_code, project_name, project_type, manager_id, department_id)
values ('XM0001', '测试项目', 'SALES', 1, 1);

insert into contract (contract_code, contract_name, contract_type, contract_direction,
                      customer_id, original_amount, owner_id)
values ('HT0001', '测试承揽合同', 'SALES', 'IN', 1, 100000.00, 1);

insert into project_contract_relation (project_id, contract_id, relation_type, allocated_ratio)
values (1, 1, 'REVENUE_SOURCE', 1.0);

update contract set contract_status = 'ACTIVE' where id = 1;

insert into contract_settlement (settlement_code, contract_id, settlement_date, amount, settlement_stage)
values ('JS0001', 1, '2026-11-10', 60000.00, 'PROGRESS');

-- 合同变更：DRAFT -> SUBMITTED -> APPROVED
insert into contract_change (contract_id, change_no, change_type, change_amount, change_date,
                             before_amount, after_amount)
values (1, 1, 'AMOUNT', 10000.00, '2026-11-01', 100000.00, 110000.00);
update contract_change set status = 'SUBMITTED', submitted_by = 1, submitted_at = now() where id = 1;
update contract_change set status = 'APPROVED', approved_by = 2, approved_at = now() where id = 1;

-- 预算：DRAFT -> SUBMITTED -> APPROVED
insert into budget_version (project_id, version_no, version_type, total_amount)
values (1, 1, 'INITIAL', 50000.00);
insert into budget_item (budget_version_id, cost_category, amount) values (1, 'OUTSOURCE', 50000.00);
update budget_version set status = 'SUBMITTED', submitted_by = 1, submitted_at = now() where id = 1;
update budget_version set status = 'APPROVED', approved_by = 2, approved_at = now() where id = 1;

-- 收入确认：DRAFT -> SUBMITTED -> CONFIRMED
insert into revenue_record (revenue_code, project_id, contract_id, revenue_date, amount, recognition_basis)
values ('SR0001', 1, 1, '2026-11-10', 60000.00, 'MILESTONE');
update revenue_record set confirmation_status = 'SUBMITTED', submitted_by = 1, submitted_at = now() where id = 1;
update revenue_record set confirmation_status = 'CONFIRMED', confirmed_by = 2,
       confirmed_at = '2026-11-10' where id = 1;

-- 成本与资金
insert into cost_record (cost_code, project_id, contract_id, cost_category, cost_date, amount)
values ('CB0001', 1, 1, 'OUTSOURCE', '2026-11-12', 30000.00);
insert into cash_record (cash_code, direction, cash_type, project_id, contract_id, amount, transaction_date)
values ('ZJ0001', 'IN', 'CONTRACT', 1, 1, 70000.00, '2026-11-15');
insert into cash_record (cash_code, direction, cash_type, project_id, contract_id, amount, transaction_date)
values ('ZJ0002', 'OUT', 'CONTRACT', 1, 1, 20000.00, '2026-11-16');

-- 资产与折旧
insert into asset (asset_code, asset_name, original_value, capitalized_value, purchase_date)
values ('ZC0001', '测试资产', 100000.00, 100000.00, '2026-11-01');
insert into depreciation_record (asset_id, period, amount) values (1, '2026-11', 1000.00);
insert into depreciation_allocation (depreciation_record_id, project_id, ratio, amount)
values (1, 1, 1.0, 1000.00);

-- 视图断言
do $$
declare v numeric;
begin
    select current_amount into v from v_contract_current_amount where contract_id = 1;
    if v <> 110000.00 then raise exception 'current_amount expected 110000, got %', v; end if;

    select receivable_balance into v from v_contract_receivable where contract_id = 1;
    if v <> 0 then raise exception 'receivable expected 0, got %', v; end if;
    select advance_balance into v from v_contract_receivable where contract_id = 1;
    if v <> 10000.00 then raise exception 'advance expected 10000, got %', v; end if;
    select settled_amount into v from v_contract_settlement where contract_id = 1;
    if v <> 60000.00 then raise exception 'settled expected 60000, got %', v; end if;

    select payable_balance into v from v_contract_payable where contract_id = 1;
    if v <> 10000.00 then raise exception 'payable expected 10000, got %', v; end if;

    select total_cost into v from v_project_cost where project_id = 1;
    if v <> 31000.00 then raise exception 'project cost expected 31000, got %', v; end if;

    select total_amount into v from v_project_current_budget where project_id = 1;
    if v <> 50000.00 then raise exception 'budget expected 50000, got %', v; end if;
end $$;

-- asOf：11-05 尚未确认/回款；11-30 应包含
do $$
declare v numeric;
begin
    select confirmed_revenue into v from fn_contract_receivable('2026-11-05') where contract_id = 1;
    if v <> 0 then raise exception 'asOf 11-05 revenue expected 0, got %', v; end if;
    select confirmed_revenue into v from fn_contract_receivable('2026-11-30') where contract_id = 1;
    if v <> 60000.00 then raise exception 'asOf 11-30 revenue expected 60000, got %', v; end if;
    select receipts into v from fn_contract_receivable('2026-11-30') where contract_id = 1;
    if v <> 70000.00 then raise exception 'asOf 11-30 receipts expected 70000, got %', v; end if;
end $$;

-- 预期失败：直接插入 APPROVED 预算
do $$
begin
    begin
        insert into budget_version (project_id, version_no, version_type, status, total_amount)
        values (1, 2, 'ADJUSTMENT', 'APPROVED', 1.00);
        raise exception 'expected direct APPROVED budget to fail';
    exception when others then
        if sqlerrm = 'expected direct APPROVED budget to fail' then raise; end if;
    end;
end $$;

-- 预期失败：直接插入 ACTIVE 合同（无项目关联）
do $$
begin
    begin
        insert into contract (contract_code, contract_name, contract_type, contract_direction,
                              customer_id, original_amount, owner_id, contract_status)
        values ('HT0002', '无项目合同', 'SALES', 'IN', 1, 1.00, 1, 'ACTIVE');
        raise exception 'expected direct ACTIVE contract to fail';
    exception when others then
        if sqlerrm = 'expected direct ACTIVE contract to fail' then raise; end if;
    end;
end $$;

-- 预期失败：删除已发生成本
do $$
begin
    begin
        delete from cost_record where id = 1;
        raise exception 'expected cost delete to fail';
    exception when others then
        if sqlerrm = 'expected cost delete to fail' then raise; end if;
    end;
end $$;

-- 预期失败：修改已确认收入金额
do $$
begin
    begin
        update revenue_record set amount = 1.00 where id = 1;
        raise exception 'expected confirmed revenue update to fail';
    exception when others then
        if sqlerrm = 'expected confirmed revenue update to fail' then raise; end if;
    end;
end $$;

-- 预期失败：TRUNCATE 已批准预算明细
do $$
begin
    begin
        execute 'truncate budget_item';
        raise exception 'expected budget_item truncate to fail';
    exception when others then
        if sqlerrm = 'expected budget_item truncate to fail' then raise; end if;
    end;
end $$;

-- 预期失败：已批准预算再插入明细
do $$
begin
    begin
        insert into budget_item (budget_version_id, cost_category, amount)
        values (1, 'OTHER', 1.00);
        raise exception 'expected approved budget item insert to fail';
    exception when others then
        if sqlerrm = 'expected approved budget item insert to fail' then raise; end if;
    end;
end $$;

-- 预期失败：删除 ACTIVE 合同的最后一条项目关联
do $$
begin
    begin
        delete from project_contract_relation where project_id = 1 and contract_id = 1;
        raise exception 'expected last relation delete to fail';
    exception when others then
        if sqlerrm = 'expected last relation delete to fail' then raise; end if;
    end;
end $$;

-- 预期失败：有已批准变更时修改合同原额
do $$
begin
    begin
        update contract set original_amount = 99999.00 where id = 1;
        raise exception 'expected original amount change to fail';
    exception when others then
        if sqlerrm = 'expected original amount change to fail' then raise; end if;
    end;
end $$;

-- 预期失败：资产形成后再录非资本化采购成本
do $$
begin
    insert into asset (asset_code, asset_name, original_value, capitalized_value, purchase_date, source_contract_id)
    values ('ZC0002', '采购资产', 100.00, 100.00, '2026-11-01', 1);
    begin
        insert into cost_record (cost_code, project_id, contract_id, cost_category, cost_date, amount, is_capitalized)
        values ('CB0002', 1, 1, 'PURCHASE', '2026-11-05', 100.00, false);
        raise exception 'expected duplicate purchase expense to fail';
    exception when others then
        if sqlerrm = 'expected duplicate purchase expense to fail' then raise; end if;
    end;
end $$;

-- asOf 后作废：按 11-30 仍应计入，当前时点应排除
update revenue_record set status = 'VOID', voided_at = '2026-12-01', voided_by = 2, void_reason = 'test'
where id = 1;

do $$
declare v numeric;
begin
    select confirmed_revenue into v from fn_contract_receivable('2026-11-30') where contract_id = 1;
    if v <> 60000.00 then raise exception 'voided-after-asOf expected 60000, got %', v; end if;
    select confirmed_revenue into v from fn_contract_receivable('2026-12-02') where contract_id = 1;
    if v <> 0 then raise exception 'after void expected 0, got %', v; end if;
end $$;

rollback;
