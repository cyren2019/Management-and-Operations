-- ============================================================
-- 部门经营管理平台 · 初始化数据（v1.1）
-- 执行顺序：schema.sql -> seed.sql
-- 说明：
--   1. 初始管理员由安装脚本生成（BCrypt），首次登录强制改密
--   2. 角色权限映射按 PRD 3.2 初始化；实施时可细调
--   3. 字典与编号规则使用 on conflict do nothing，可重复执行
-- ============================================================

-- 单部门
insert into department (code, name)
values ('D001', '默认部门')
on conflict (code) do nothing;

-- 六类角色
insert into role (code, name, description) values
    ('DEPT_HEAD',       '部门负责人',   '全局只读、审批与经营目标管理'),
    ('OPS_ADMIN',       '经营管理员',   '经营台账、合同、预算与报表管理'),
    ('PROJECT_MANAGER', '项目经理',     '本人负责项目的进度、成本与资料'),
    ('BUSINESS',        '商务人员',     '客户、供应商、承揽/外委/采购合同'),
    ('FINANCE',         '财务管理人员', '收入、成本、回款、付款与经营数据'),
    ('RD',              '研发人员',     '研发项目、任务、投入与成果')
on conflict (code) do nothing;

-- 权限点目录
insert into permission (code, name, type, module, sort_no) values
    ('menu.dashboard',        '经营驾驶舱', 'MENU', 'dashboard', 10),
    ('menu.ops',              '经营管理',   'MENU', 'ops',       20),
    ('menu.project',          '项目管理',   'MENU', 'project',   30),
    ('menu.contract',         '合同管理',   'MENU', 'contract',  40),
    ('menu.rd',               '研发管理',   'MENU', 'rd',        50),
    ('menu.cost',             '成本管理',   'MENU', 'cost',      60),
    ('menu.fund',             '资金管理',   'MENU', 'fund',      70),
    ('menu.asset',            '资本与资产', 'MENU', 'asset',     80),
    ('menu.report',           '经营分析',   'MENU', 'report',    90),
    ('menu.system',           '系统管理',   'MENU', 'system',   100),

    ('dashboard.view',        '查看驾驶舱', 'ACTION', 'dashboard', 10),
    ('project.view',          '查看项目',   'ACTION', 'project',  10),
    ('project.create',        '新建项目',   'ACTION', 'project',  20),
    ('project.update',        '编辑项目',   'ACTION', 'project',  30),
    ('project.archive',       '归档项目',   'ACTION', 'project',  40),
    ('project.export',        '导出项目',   'ACTION', 'project',  50),
    ('project.member',        '维护项目成员', 'ACTION', 'project', 60),
    ('project.progress',      '更新项目进度', 'ACTION', 'project', 70),

    ('contract.view',         '查看合同',   'ACTION', 'contract', 10),
    ('contract.create',       '新建合同',   'ACTION', 'contract', 20),
    ('contract.update',       '编辑合同',   'ACTION', 'contract', 30),
    ('contract.change',       '录入合同变更', 'ACTION', 'contract', 40),
    ('contract.export',       '导出合同',   'ACTION', 'contract', 50),
    ('contract.graph',        '查看合同图谱', 'ACTION', 'contract', 60),
    ('contract.terminate',    '终止合同',   'ACTION', 'contract', 70),
    ('settlement.manage',     '维护合同结算', 'ACTION', 'contract', 80),
    ('milestone.manage',      '维护履约节点', 'ACTION', 'contract', 90),

    ('budget.view',           '查看预算',   'ACTION', 'cost',     10),
    ('budget.edit',           '编制预算',   'ACTION', 'cost',     20),
    ('cost.view',             '查看成本',   'ACTION', 'cost',     30),
    ('cost.create',           '录入成本',   'ACTION', 'cost',     40),
    ('cost.update',           '编辑成本',   'ACTION', 'cost',     45),
    ('cost.void',             '作废成本',   'ACTION', 'cost',     46),
    ('cost.export',           '导出成本',   'ACTION', 'cost',     50),

    ('fund.view',             '查看资金',   'ACTION', 'fund',     10),
    ('revenue.create',        '录入收入确认', 'ACTION', 'fund',     20),
    ('revenue.update',        '编辑收入确认', 'ACTION', 'fund',     21),
    ('revenue.void',          '作废收入确认', 'ACTION', 'fund',     22),
    ('cash.create',           '录入收付款', 'ACTION', 'fund',     30),
    ('cash.update',           '编辑收付款', 'ACTION', 'fund',     31),
    ('cash.void',             '作废收付款', 'ACTION', 'fund',     32),
    ('fund.export',           '导出资金数据', 'ACTION', 'fund',     40),

    ('rd.view',               '查看研发',   'ACTION', 'rd',       10),
    ('rd.edit',               '维护研发项目与成果', 'ACTION', 'rd', 20),
    ('rd.profile',            '维护研发档案', 'ACTION', 'rd',      25),
    ('rd.export',             '导出研发数据', 'ACTION', 'rd',      30),

    ('asset.view',            '查看资产',   'ACTION', 'asset',    10),
    ('asset.edit',            '维护资产',   'ACTION', 'asset',    20),
    ('asset.dispose',         '处置资产',   'ACTION', 'asset',    25),
    ('asset.export',          '导出资产',   'ACTION', 'asset',    30),

    ('report.view',           '查看经营分析', 'ACTION', 'report',  10),
    ('report.export',         '导出经营报表', 'ACTION', 'report',  20),

    ('import.view',           '查看导入批次', 'ACTION', 'system', 5),
    ('import.execute',        '执行 Excel 导入', 'ACTION', 'system', 10),
    ('import.revoke',         '撤销导入批次', 'ACTION', 'system', 20),
    ('import.opening_approve','审核期初导入', 'ACTION', 'system', 25),
    ('system.user',           '用户与角色管理', 'ACTION', 'system', 30),
    ('system.dict',           '字典与编号规则', 'ACTION', 'system', 40),
    ('system.target',         '维护年度经营目标', 'ACTION', 'system', 50),
    ('audit.view',            '查看审计日志', 'ACTION', 'system', 60),
    ('audit.export',          '导出审计日志', 'ACTION', 'system', 70),
    ('approval.view',         '查看审批记录', 'ACTION', 'system', 80),
    ('attachment.upload',     '上传附件',   'ACTION', 'system', 90),

    ('approve.contract_change','审核合同变更', 'AUDIT', 'contract', 10),
    ('approve.budget',         '审核预算版本', 'AUDIT', 'cost',     10),
    ('approve.revenue',        '审核收入确认', 'AUDIT', 'fund',     10),
    ('force.status_change',    '强制状态变更', 'AUDIT', 'project',  10)
on conflict (code) do nothing;

-- 角色 → 菜单
insert into role_permission (role_id, permission_id)
select r.id, p.id
from role r
join permission p on p.type = 'MENU'
where r.code = 'OPS_ADMIN'
on conflict do nothing;

insert into role_permission (role_id, permission_id)
select r.id, p.id
from role r
join permission p on p.type = 'MENU'
where r.code = 'DEPT_HEAD'
  and p.code in ('menu.dashboard','menu.ops','menu.project','menu.contract',
                 'menu.rd','menu.cost','menu.fund','menu.asset','menu.report','menu.system')
on conflict do nothing;

insert into role_permission (role_id, permission_id)
select r.id, p.id
from role r
join permission p on p.code in (
    'menu.dashboard','menu.project','menu.contract','menu.cost','menu.fund','menu.asset','menu.rd'
)
where r.code = 'PROJECT_MANAGER'
on conflict do nothing;

insert into role_permission (role_id, permission_id)
select r.id, p.id
from role r
join permission p on p.code in (
    'menu.dashboard','menu.project','menu.contract','menu.cost','menu.fund','menu.asset'
)
where r.code = 'BUSINESS'
on conflict do nothing;

insert into role_permission (role_id, permission_id)
select r.id, p.id
from role r
join permission p on p.code in (
    'menu.dashboard','menu.ops','menu.project','menu.contract','menu.cost','menu.fund',
    'menu.rd','menu.asset','menu.report'
)
where r.code = 'FINANCE'
on conflict do nothing;

insert into role_permission (role_id, permission_id)
select r.id, p.id
from role r
join permission p on p.code in (
    'menu.dashboard','menu.project','menu.contract','menu.rd','menu.cost','menu.asset'
)
where r.code = 'RD'
on conflict do nothing;

-- 角色 → 操作与审核
insert into role_permission (role_id, permission_id)
select r.id, p.id
from role r
join permission p on p.code in (
    'dashboard.view','project.view','contract.view','contract.graph',
    'budget.view','cost.view','fund.view','rd.view','asset.view',
    'report.view','report.export','audit.view','audit.export',
    'approve.contract_change','approve.budget','approve.revenue',
    'force.status_change','system.target','approval.view','import.view'
)
where r.code = 'DEPT_HEAD'
on conflict do nothing;

insert into role_permission (role_id, permission_id)
select r.id, p.id
from role r
join permission p on true
where r.code = 'OPS_ADMIN'
on conflict do nothing;

insert into role_permission (role_id, permission_id)
select r.id, p.id
from role r
join permission p on p.code in (
    'dashboard.view','project.view','project.create','project.update','project.archive',
    'project.export','project.member','project.progress',
    'contract.view','contract.graph','budget.view','budget.edit',
    'cost.view','cost.create','fund.view','rd.view','asset.view',
    'attachment.upload','approval.view'
)
where r.code = 'PROJECT_MANAGER'
on conflict do nothing;

insert into role_permission (role_id, permission_id)
select r.id, p.id
from role r
join permission p on p.code in (
    'dashboard.view','project.view','contract.view','contract.create','contract.update',
    'contract.change','contract.export','contract.graph','contract.terminate',
    'settlement.manage','milestone.manage','cost.view','fund.view',
    'asset.view','asset.edit','attachment.upload','approval.view'
)
where r.code = 'BUSINESS'
on conflict do nothing;

insert into role_permission (role_id, permission_id)
select r.id, p.id
from role r
join permission p on p.code in (
    'dashboard.view','project.view','contract.view','budget.view','budget.edit',
    'cost.view','cost.create','cost.update','cost.void','cost.export',
    'fund.view','revenue.create','revenue.update','revenue.void',
    'cash.create','cash.update','cash.void','fund.export',
    'rd.view','asset.view','report.view','report.export',
    'import.view','import.execute','system.dict',
    'approve.revenue','attachment.upload','approval.view'
)
where r.code = 'FINANCE'
on conflict do nothing;

insert into role_permission (role_id, permission_id)
select r.id, p.id
from role r
join permission p on p.code in (
    'dashboard.view','project.view','contract.view','rd.view','rd.edit','rd.profile','rd.export',
    'cost.view','cost.create','asset.view',
    'attachment.upload','approval.view'
)
where r.code = 'RD'
on conflict do nothing;

-- 期初导入审核仅部门负责人/经营管理员
insert into role_permission (role_id, permission_id)
select r.id, p.id
from role r
join permission p on p.code = 'import.opening_approve'
where r.code in ('DEPT_HEAD', 'OPS_ADMIN')
on conflict do nothing;

-- 导入撤销仅经营管理员（部门负责人可查看，不默认给撤销）
insert into role_permission (role_id, permission_id)
select r.id, p.id
from role r
join permission p on p.code = 'import.revoke'
where r.code = 'OPS_ADMIN'
on conflict do nothing;

-- 字典
insert into dict_item (dict_type, dict_code, dict_name, sort_no) values
    ('COST_CATEGORY', 'LABOR',        '人工成本',   10),
    ('COST_CATEGORY', 'OUTSOURCE',    '外委成本',   20),
    ('COST_CATEGORY', 'PURCHASE',     '采购成本',   30),
    ('COST_CATEGORY', 'TRAVEL',       '差旅成本',   40),
    ('COST_CATEGORY', 'RD',           '研发成本',   50),
    ('COST_CATEGORY', 'DEPRECIATION', '资产折旧',   60),
    ('COST_CATEGORY', 'OVERHEAD',     '管理费用',   70),
    ('COST_CATEGORY', 'OTHER',        '其他成本',   80),

    ('PROJECT_SOURCE', 'SELF',        '自主承揽',   10),
    ('PROJECT_SOURCE', 'CLIENT',      '客户委托',   20),
    ('PROJECT_SOURCE', 'INTERNAL',    '内部立项',   30),
    ('PROJECT_SOURCE', 'OTHER',       '其他来源',   40),

    ('ASSET_CATEGORY', 'EQUIPMENT',   '设备',       10),
    ('ASSET_CATEGORY', 'INSTRUMENT',  '仪器',       20),
    ('ASSET_CATEGORY', 'SOFTWARE',    '软件',       30),
    ('ASSET_CATEGORY', 'FACILITY',    '设施',       40),
    ('ASSET_CATEGORY', 'OTHER',       '其他',       50),

    ('INVESTMENT_CATEGORY', 'EQUIPMENT',  '设备购置', 10),
    ('INVESTMENT_CATEGORY', 'INSTRUMENT', '仪器购置', 20),
    ('INVESTMENT_CATEGORY', 'SOFTWARE',   '软件购置', 30),
    ('INVESTMENT_CATEGORY', 'FACILITY',   '设施建设', 40),
    ('INVESTMENT_CATEGORY', 'OTHER',      '其他投入', 50),

    ('DELIVERABLE_TYPE', 'PATENT',    '专利',       10),
    ('DELIVERABLE_TYPE', 'SOFTWARE',  '软件著作',   20),
    ('DELIVERABLE_TYPE', 'SOLUTION',  '技术方案',   30),
    ('DELIVERABLE_TYPE', 'PROTOTYPE', '样机',       40),
    ('DELIVERABLE_TYPE', 'OTHER',     '其他',       50),

    ('RD_MATURITY', 'BASIC',             '基础研究',   10),
    ('RD_MATURITY', 'PROOF',             '技术验证',   20),
    ('RD_MATURITY', 'PROTOTYPE',         '原型',       30),
    ('RD_MATURITY', 'ENGINEERING',       '工程化',     40),
    ('RD_MATURITY', 'INDUSTRIALIZATION', '产业化',     50),

    ('PAYMENT_METHOD', 'BANK',        '银行转账',   10),
    ('PAYMENT_METHOD', 'ACCEPTANCE',  '银行承兑',   20),
    ('PAYMENT_METHOD', 'CASH',        '现金',       30),
    ('PAYMENT_METHOD', 'OTHER',       '其他',       40)
on conflict (dict_type, dict_code) do nothing;

-- 编号规则
insert into number_rule (biz_type, prefix, date_pattern, seq_width) values
    ('PROJECT',        'XM', 'YYYY',     4),
    ('CONTRACT',       'HT', 'YYYY',     4),
    ('SETTLEMENT',     'JS', 'YYYY',     5),
    ('COST',           'CB', 'YYYY',     5),
    ('REVENUE',        'SR', 'YYYY',     5),
    ('CASH',           'ZJ', 'YYYY',     5),
    ('ASSET',          'ZC', 'YYYY',     4),
    ('RD_DELIVERABLE', 'CG', 'YYYY',     4),
    ('ALLOCATION',     'FT', 'YYYY',     4),
    ('IMPORT',         'DR', 'YYYYMMDD', 4),
    ('COUNTERPARTY',   'WL', 'YYYY',     4)
on conflict (biz_type) do nothing;
