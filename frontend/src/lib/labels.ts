export type Dict = Record<string, string>

export const PROJECT_TYPES: Dict = {
  SALES: '承揽',
  RD: '研发',
  CAPITAL: '资本',
  INTERNAL: '内部',
}

export const PROJECT_STATUS: Dict = {
  PENDING: '待立项',
  ACTIVE: '执行中',
  SUSPENDED: '已暂停',
  COMPLETED: '已完成',
  ARCHIVED: '已归档',
}

export const CONTRACT_TYPES: Dict = {
  SALES: '承揽',
  OUTSOURCE: '外委',
  PURCHASE: '采购',
  OTHER: '其他',
}

export const CONTRACT_DIRECTIONS: Dict = {
  IN: '收入',
  OUT: '支出',
}

export const CONTRACT_STATUS: Dict = {
  DRAFT: '草稿',
  ACTIVE: '生效',
  SUSPENDED: '已暂停',
  COMPLETED: '已完成',
  TERMINATED: '已终止',
}

export const CHANGE_TYPES: Dict = {
  AMOUNT: '金额变更',
  TERMS: '条款变更',
  SUPPLEMENT: '补充协议',
}

export const CHANGE_STATUS: Dict = {
  DRAFT: '草稿',
  SUBMITTED: '待审核',
  APPROVED: '已通过',
  REJECTED: '已驳回',
}

export const PROJECT_RELATION_TYPES: Dict = {
  PARENT_CHILD: '父子项目',
  RELATED: '相关项目',
}

export const CONTRACT_RELATION_TYPES: Dict = {
  REVENUE_SOURCE: '收入来源',
  OUTSOURCE_COST: '外委成本',
  PURCHASE_COST: '采购成本',
  OTHER: '其他',
}

export const CONTRACT_LINK_TYPES: Dict = {
  OUTSOURCE_OF: '外委来源',
}

export const MEMBER_ROLES: Dict = {
  MEMBER: '成员',
  OBSERVER: '观察者',
}

export const MILESTONE_TYPES: Dict = {
  DELIVERY: '交付节点',
  COLLECTION: '收款节点',
  PAYMENT: '付款节点',
}

export const MILESTONE_TYPES_BY_CONTRACT: Record<string, Dict> = {
  SALES: { COLLECTION: '收款节点', DELIVERY: '交付节点' },
  OUTSOURCE: { PAYMENT: '付款节点', DELIVERY: '交付节点' },
  PURCHASE: { PAYMENT: '付款节点', DELIVERY: '交付节点' },
  OTHER: MILESTONE_TYPES,
}

export const CASH_TYPES: Dict = {
  CONTRACT: '合同收付',
  ASSET_PURCHASE: '资产购置',
  OPERATING: '运营支出',
  OTHER: '其他',
}

export const CASH_STATUS: Dict = {
  ACTIVE: '有效',
  VOID: '已作废',
}

export const TAX_STATUS: Dict = {
  INCLUDED: '含税',
  EXCLUDED: '不含税',
  UNCONFIRMED: '未确认',
}

export const USER_STATUS: Dict = {
  ACTIVE: '启用',
  DISABLED: '停用',
}

export const ROLE_NAMES: Dict = {
  OPS_ADMIN: '经营管理员',
  DEPT_HEAD: '部门负责人',
  BUSINESS: '商务',
  PROJECT_MANAGER: '项目经理',
  FINANCE: '财务',
  RD: '研发',
}

export const PERMISSION_MODULES: Dict = {
  dashboard: '驾驶舱',
  ops: '经营管理',
  project: '项目',
  contract: '合同',
  cost: '成本',
  fund: '资金',
  rd: '研发',
  asset: '资本与资产',
  report: '经营分析',
  system: '系统管理',
}

export function label(dict: Dict, value: string | null | undefined): string {
  if (!value) return '—'
  return dict[value] ?? value
}

export type Tone = 'gray' | 'blue' | 'green' | 'amber' | 'red' | 'violet'

const TONES: Dict = {
  PENDING: 'amber',
  ACTIVE: 'green',
  SUSPENDED: 'amber',
  COMPLETED: 'blue',
  ARCHIVED: 'gray',
  DRAFT: 'gray',
  SUBMITTED: 'amber',
  APPROVED: 'green',
  REJECTED: 'red',
  TERMINATED: 'red',
  VOID: 'red',
  DISABLED: 'gray',
  ENABLED: 'green',
}

export function toneOf(status: string | null | undefined): Tone {
  if (!status) return 'gray'
  return (TONES[status] as Tone) ?? 'blue'
}
