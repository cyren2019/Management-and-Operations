-- V11: 执行分析索引 + 合同-项目关联规则调整
-- ADR-0023：仅外委合同豁免项目关联；承揽、采购与其他合同进入 ACTIVE 仍必须关联项目。

create or replace function trg_contract_active_requires_project() returns trigger
language plpgsql as $$
begin
    if new.contract_status = 'ACTIVE' and new.contract_type <> 'OUTSOURCE' then
        if not exists (select 1 from project_contract_relation
                       where contract_id = new.id) then
            raise exception 'contract % cannot be ACTIVE without a project', new.id;
        end if;
    end if;
    return new;
end;
$$;

-- 外委可以没有项目，"无共同项目"不再作为数据质量警告（ADR-0023）
drop view if exists v_outsource_relation_project_check;

-- 合同执行视图：按合同 + 节点类型 + 计划日期取数
create index if not exists ix_milestone_contract_type_date
    on contract_milestone (contract_id, milestone_type, planned_date);

-- 部门月度收付款：只取有效、非期初流水
create index if not exists ix_cash_active_dir_date
    on cash_record (direction, transaction_date)
    where status = 'ACTIVE' and is_opening = false;
