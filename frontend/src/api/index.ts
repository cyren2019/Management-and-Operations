import { http, query } from './http'
import type {
  Attachment,
  CashRecord,
  CashSummary,
  Contract,
  ContractChange,
  ContractExecution,
  ContractProject,
  ContractRelation,
  ContractRelationInput,
  ContractRelationUpdate,
  Counterparty,
  DashboardIncomeExpense,
  DictItem,
  GraphView,
  Me,
  Member,
  Milestone,
  MilestoneDrilldown,
  NumberRule,
  PageResult,
  Permission,
  Project,
  ProjectContract,
  ProjectRelation,
  ProgressRecord,
  Role,
  SalesExecution,
  SessionView,
  User,
  UserLookup,
} from './types'

export const authApi = {
  login: (username: string, password: string) =>
    http.post<Me>('/auth/login', { username, password }),
  me: () => http.get<Me>('/auth/me'),
  logout: () => http.post<void>('/auth/logout'),
  changePassword: (oldPassword: string, newPassword: string) =>
    http.post<void>('/auth/change-password', { oldPassword, newPassword }),
}

export interface ProjectQuery {
  keyword?: string
  type?: string
  status?: string
  managerId?: number | null
  page?: number
  size?: number
}

export const projectApi = {
  list: (params: ProjectQuery) => http.get<PageResult<Project>>('/projects' + query({ ...params })),
  get: (id: number) => http.get<Project>(`/projects/${id}`),
  create: (body: Record<string, unknown>) => http.post<Project>('/projects', body),
  update: (id: number, body: Record<string, unknown>) => http.put<Project>(`/projects/${id}`, body),
  changeStatus: (id: number, targetStatus: string, reason: string | null, version: number) =>
    http.post<Project>(`/projects/${id}/status`, { targetStatus, reason, version }),
  members: (id: number) => http.get<Member[]>(`/projects/${id}/members`),
  addMember: (id: number, userId: number, memberRole: string) =>
    http.post<void>(`/projects/${id}/members`, { userId, memberRole }),
  removeMember: (id: number, userId: number) =>
    http.delete<void>(`/projects/${id}/members/${userId}`),
  relations: (id: number) => http.get<ProjectRelation[]>(`/projects/${id}/relations`),
  addRelation: (id: number, relatedProjectId: number, relationType: string, description: string) =>
    http.post<void>(`/projects/${id}/relations`, { relatedProjectId, relationType, description }),
  progress: (id: number) => http.get<ProgressRecord[]>(`/projects/${id}/progress`),
  saveProgress: (id: number, period: string, progressPercent: number, remark: string) =>
    http.post<ProgressRecord>(`/projects/${id}/progress`, { period, progressPercent, remark }),
  contracts: (id: number) => http.get<ProjectContract[]>(`/projects/${id}/contracts`),
}

export interface ContractQuery {
  keyword?: string
  type?: string
  status?: string
  ownerId?: number | null
  page?: number
  size?: number
}

export const contractApi = {
  list: (params: ContractQuery) => http.get<PageResult<Contract>>('/contracts' + query({ ...params })),
  get: (id: number) => http.get<Contract>(`/contracts/${id}`),
  create: (body: Record<string, unknown>) => http.post<Contract>('/contracts', body),
  update: (id: number, body: Record<string, unknown>) => http.put<Contract>(`/contracts/${id}`, body),
  changeStatus: (id: number, targetStatus: string, reason: string | null, version: number) =>
    http.post<Contract>(`/contracts/${id}/status`, { targetStatus, reason, version }),
  projects: (id: number) => http.get<ContractProject[]>(`/contracts/${id}/projects`),
  addProject: (id: number, body: Record<string, unknown>) =>
    http.post<void>(`/contracts/${id}/projects`, body),
  removeProject: (id: number, projectId: number) =>
    http.delete<void>(`/contracts/${id}/projects/${projectId}`),
  relations: (id: number) => http.get<ContractRelation[]>(`/contracts/${id}/relations`),
  addRelation: (id: number, body: ContractRelationInput) =>
    http.post<void>(`/contracts/${id}/relations`, body),
  updateRelation: (id: number, relationId: number, body: ContractRelationUpdate) =>
    http.put<void>(`/contracts/${id}/relations/${relationId}`, body),
  removeRelation: (id: number, relationId: number) =>
    http.delete<void>(`/contracts/${id}/relations/${relationId}`),
  changes: (id: number) => http.get<ContractChange[]>(`/contracts/${id}/changes`),
  createChange: (id: number, body: Record<string, unknown>) =>
    http.post<ContractChange>(`/contracts/${id}/changes`, body),
  submitChange: (id: number, changeId: number) =>
    http.post<ContractChange>(`/contracts/${id}/changes/${changeId}/submit`),
  approveChange: (id: number, changeId: number) =>
    http.post<ContractChange>(`/contracts/${id}/changes/${changeId}/approve`),
  rejectChange: (id: number, changeId: number, reason: string) =>
    http.post<ContractChange>(`/contracts/${id}/changes/${changeId}/reject`, { reason }),
}

export const counterpartyApi = {
  list: (params: {
    keyword?: string
    role?: string
    status?: string
    page?: number
    size?: number
  }) => http.get<PageResult<Counterparty>>('/counterparties' + query({ ...params })),
  get: (id: number) => http.get<Counterparty>(`/counterparties/${id}`),
  create: (body: Record<string, unknown>) => http.post<Counterparty>('/counterparties', body),
  update: (id: number, version: number, body: Record<string, unknown>) =>
    http.put<Counterparty>(`/counterparties/${id}?version=${version}`, body),
  changeStatus: (id: number, status: string, version: number) =>
    http.post<Counterparty>(`/counterparties/${id}/status`, { status, version }),
}

export const attachmentApi = {
  list: (bizType: string, bizId: number) =>
    http.get<Attachment[]>('/attachments' + query({ bizType, bizId })),
  upload: (bizType: string, bizId: number, file: File) => {
    const form = new FormData()
    form.set('bizType', bizType)
    form.set('bizId', String(bizId))
    form.set('file', file)
    return http.upload<Attachment>('/attachments', form)
  },
  remove: (id: number) => http.delete<void>(`/attachments/${id}`),
}

export const userApi = {
  list: (params: { keyword?: string; status?: string; page?: number; size?: number }) =>
    http.get<PageResult<User>>('/users' + query({ ...params })),
  lookup: (keyword?: string) => http.get<UserLookup[]>('/users/lookup' + query({ keyword })),
  create: (body: Record<string, unknown>) => http.post<User>('/users', body),
  update: (id: number, body: Record<string, unknown>) => http.put<User>(`/users/${id}`, body),
  resetPassword: (id: number, newPassword?: string) =>
    http.post<{ userId: number; temporaryPassword: string | null; mustChangePassword: boolean }>(
      `/users/${id}/reset-password`,
      { newPassword: newPassword ?? null },
    ),
  forceLogout: (id: number) =>
    http.post<{ expiredSessions: number }>(`/users/${id}/force-logout`),
  sessions: (id: number) => http.get<SessionView[]>(`/users/${id}/sessions`),
}

export const roleApi = {
  list: () => http.get<Role[]>('/roles'),
  permissions: () => http.get<Permission[]>('/permissions'),
  updatePermissions: (id: number, codes: string[]) =>
    http.put<Role>(`/roles/${id}/permissions`, { codes }),
}

export const dictionaryApi = {
  list: (types?: string[]) => http.get<DictItem[]>('/dictionaries' + query({ types: types?.join(',') })),
}

export const numberRuleApi = {
  list: () => http.get<NumberRule[]>('/number-rules'),
}

export interface GraphQuery {
  keyword?: string
  contractStatus?: string
  ownerId?: number | null
  contractId?: number | null
  includeIsolated?: boolean
}

export const relationApi = {
  graph: (params: GraphQuery) => http.get<GraphView>('/relations/graph' + query({ ...params })),
}

export const milestoneApi = {
  list: (contractId: number) =>
    http.get<Milestone[]>(`/contracts/${contractId}/milestones`),
  create: (contractId: number, body: Record<string, unknown>) =>
    http.post<Milestone>(`/contracts/${contractId}/milestones`, body),
  update: (contractId: number, milestoneId: number, body: Record<string, unknown>) =>
    http.put<Milestone>(`/contracts/${contractId}/milestones/${milestoneId}`, body),
  remove: (contractId: number, milestoneId: number) =>
    http.delete<void>(`/contracts/${contractId}/milestones/${milestoneId}`),
  generate: (contractId: number, body: Record<string, unknown>) =>
    http.post<Milestone[]>(`/contracts/${contractId}/milestones/generate`, body),
}

export interface CashQuery {
  contractId?: number | null
  from?: string | null
  to?: string | null
  direction?: string | null
  cashType?: string | null
  page?: number
  size?: number
}

export const cashApi = {
  list: (params: CashQuery) =>
    http.get<PageResult<CashRecord>>('/cash-records' + query({ ...params })),
  summary: (contractId: number) =>
    http.get<CashSummary>('/cash-records/summary' + query({ contractId })),
  create: (body: Record<string, unknown>) => http.post<CashRecord>('/cash-records', body),
  update: (id: number, body: Record<string, unknown>) =>
    http.put<CashRecord>(`/cash-records/${id}`, body),
  void: (id: number, body: Record<string, unknown>) =>
    http.post<CashRecord>(`/cash-records/${id}/void`, body),
  reverse: (id: number, body: Record<string, unknown>) =>
    http.post<CashRecord>(`/cash-records/${id}/reverse`, body),
}

export const analyticsApi = {
  incomeExpense: (year: number, month?: number | null) =>
    http.get<DashboardIncomeExpense>(
      '/analytics/dashboard/income-expense' + query({ year, month }),
    ),
  salesExecution: (year: number) =>
    http.get<SalesExecution[]>('/analytics/dashboard/sales-execution' + query({ year })),
  execution: (contractId: number) =>
    http.get<ContractExecution>(`/analytics/contracts/${contractId}/execution`),
  dashboardMilestones: (from: string, to: string) =>
    http.get<MilestoneDrilldown[]>(
      '/analytics/dashboard/milestones' + query({ from, to }),
    ),
}
