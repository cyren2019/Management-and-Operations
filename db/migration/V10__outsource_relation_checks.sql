-- V10: 外委来源关联的日检视图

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
