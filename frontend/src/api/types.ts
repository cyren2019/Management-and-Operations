export interface PageResult<T> {
  items: T[]
  total: number
  page: number
  size: number
}

export interface Me {
  id: number
  username: string
  displayName: string
  roles: string[]
  permissions: string[]
  mustChangePassword: boolean
}

export interface Project {
  id: number
  projectCode: string
  projectName: string
  projectType: string
  projectStatus: string
  departmentId: number
  managerId: number
  customerId: number | null
  projectSource: string | null
  plannedStartDate: string | null
  plannedEndDate: string | null
  actualStartDate: string | null
  actualEndDate: string | null
  projectGoal: string | null
  description: string | null
  archivedAt: string | null
  archivedBy: number | null
  archiveReason: string | null
  createdAt: string
  updatedAt: string
  version: number
}

export interface Member {
  userId: number
  username: string
  displayName: string
  memberRole: string
}

export interface ProjectRelation {
  id: number
  relatedProjectId: number
  relatedProjectCode: string
  relatedProjectName: string
  relationType: string
  description: string | null
}

export interface ProgressRecord {
  id: number
  period: string
  progressPercent: number
  remark: string | null
  createdBy: number | null
  createdAt: string
}

export interface ProjectContract {
  contractId: number
  contractCode: string
  contractName: string
  contractType: string
  contractDirection: string
  contractStatus: string
  currentAmount: number | string
  relationType: string
  allocatedAmount: number | string | null
  allocatedRatio: number | string | null
  allocationMethod: string | null
  description: string | null
}

export interface Contract {
  id: number
  contractCode: string
  contractName: string
  contractType: string
  contractDirection: string
  customerId: number | null
  supplierId: number | null
  signDate: string | null
  startDate: string | null
  endDate: string | null
  originalAmount: number | string
  currentAmount: number | string
  taxStatus: string
  contractStatus: string
  ownerId: number
  completedAt: string | null
  terminatedAt: string | null
  terminatedBy: number | null
  terminateReason: string | null
  remark: string | null
  createdAt: string
  updatedAt: string
  version: number
  unlinkedOutsource: boolean
}

export interface ContractRelation {
  id: number
  outsourcingContractId: number
  outsourcingContractCode: string
  outsourcingContractName: string
  contractingContractId: number
  contractingContractCode: string
  contractingContractName: string
  relationType: string
  allocatedAmount: number | string | null
  allocatedRatio: number | string | null
  outsourcingAmount: number | string | null
  hasCommonProject: boolean
  description: string | null
  createdAt: string
}

export interface ContractRelationInput {
  relatedContractId: number
  allocatedAmount?: number | string | null
  allocatedRatio?: number | string | null
  description?: string | null
}

export interface ContractRelationUpdate {
  allocatedAmount?: number | string | null
  allocatedRatio?: number | string | null
  description?: string | null
}

export interface ContractProject {
  id: number
  projectId: number
  projectCode: string
  projectName: string
  relationType: string
  allocatedAmount: number | string | null
  allocatedRatio: number | string | null
  allocationMethod: string | null
  description: string | null
}

export interface ContractChange {
  id: number
  changeNo: number
  changeType: string
  changeAmount: number | string
  changeDate: string
  effectiveDate: string | null
  status: string
  beforeAmount: number | string | null
  afterAmount: number | string | null
  description: string | null
  submittedBy: number | null
  submittedAt: string | null
  approvedBy: number | null
  approvedAt: string | null
  rejectedBy: number | null
  rejectedAt: string | null
  rejectReason: string | null
  version: number
}

export interface Counterparty {
  id: number
  code: string
  name: string
  shortName: string | null
  customer: boolean
  supplier: boolean
  contactName: string | null
  contactPhone: string | null
  email: string | null
  address: string | null
  taxNo: string | null
  status: string
  remark: string | null
  createdAt: string
  updatedAt: string
  version: number
}

export interface Attachment {
  id: number
  bizType: string
  bizId: number
  fileName: string
  contentType: string
  sizeBytes: number
  contentHash: string
  uploadedBy: number | null
  createdAt: string
}

export interface User {
  id: number
  username: string
  displayName: string
  phone: string | null
  email: string | null
  status: string
  mustChangePassword: boolean
  lockedUntil: string | null
  lastLoginAt: string | null
  createdAt: string
  roles: string[]
}

export interface UserLookup {
  id: number
  username: string
  displayName: string
}

export interface SessionView {
  id: string
  lastRequest: string
  expired: boolean
}

export interface Role {
  id: number
  code: string
  name: string
  description: string | null
  permissions: string[]
}

export interface Permission {
  id: number
  code: string
  name: string
  type: string
  module: string
  sortNo: number
}

export interface DictItem {
  type: string
  code: string
  name: string
  sortNo: number
}

export interface NumberRule {
  bizType: string
  prefix: string
  datePattern: string
  seqWidth: number
  enabled: boolean
}

export interface GraphNode {
  id: string
  kind: 'CONTRACT'
  bizId: number
  code: string
  name: string
  subType: string
  status: string
  direction: string | null
  amount: number | string | null
}

export interface GraphEdge {
  id: string
  relationId: number
  source: string
  target: string
  relationType: string
  allocatedAmount: number | string | null
  allocatedRatio: number | string | null
  contractAmount: number | string
  weight: number | string
  description: string | null
}

export interface GraphView {
  nodes: GraphNode[]
  edges: GraphEdge[]
  truncated: boolean
}

export interface FieldError {
  field: string
  message: string
}
