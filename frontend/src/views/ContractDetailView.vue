<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { contractApi, counterpartyApi, projectApi, userApi } from '../api'
import type {
  Contract,
  ContractChange,
  ContractProject,
  ContractRelation,
  Counterparty,
  Project,
  UserLookup,
} from '../api/types'
import AttachmentPanel from '../components/AttachmentPanel.vue'
import CashPanel from '../components/CashPanel.vue'
import ContractExecutionPanel from '../components/ContractExecutionPanel.vue'
import ContractFormModal from '../components/ContractFormModal.vue'
import MilestonePanel from '../components/MilestonePanel.vue'
import Modal from '../components/Modal.vue'
import MoneyText from '../components/MoneyText.vue'
import StatusTag from '../components/StatusTag.vue'
import { auth, can } from '../stores/auth'
import { fmtDate, fmtDateTime } from '../lib/format'
import {
  CHANGE_STATUS,
  CHANGE_TYPES,
  CONTRACT_DIRECTIONS,
  CONTRACT_RELATION_TYPES,
  CONTRACT_STATUS,
  CONTRACT_TYPES,
  TAX_STATUS,
  label,
} from '../lib/labels'
import { toast } from '../stores/toast'

const route = useRoute()
const router = useRouter()
const id = Number(route.params.id)

// Rendered only after a successful load; see ProjectDetailView for the rationale.
const contract = ref<Contract>(undefined as unknown as Contract)
const linkedProjects = ref<ContractProject[]>([])
const linkedRelations = ref<ContractRelation[]>([])
const changes = ref<ContractChange[]>([])
const allProjects = ref<Project[]>([])
const users = ref<UserLookup[]>([])
const counterparties = ref<Counterparty[]>([])
const salesContracts = ref<Contract[]>([])

const loading = ref(true)
const error = ref('')
const tab = ref(String(route.query.tab ?? 'basic'))

function openGraph() {
  if (!contract.value) return
  void router.push({ path: '/relations', query: { contractId: String(contract.value.id) } })
}

const showEdit = ref(false)
const showStatus = ref(false)
const statusTarget = ref('')
const statusReason = ref('')
const statusBusy = ref(false)

const projectForm = reactive({
  projectId: 0,
  relationType: 'REVENUE_SOURCE',
  allocatedAmount: '' as number | string,
  description: '',
})
const projectBusy = ref(false)
const removingProject = ref<number | null>(null)

const relationForm = reactive({
  relatedContractId: 0,
  allocatedAmount: '' as number | string,
  allocatedRatio: '' as number | string,
  description: '',
})
const relationBusy = ref(false)
const removingRelation = ref<number | null>(null)
const relationEdit = ref<ContractRelation | null>(null)
const relationEditForm = reactive({
  allocatedAmount: '' as number | string,
  allocatedRatio: '' as number | string,
  description: '',
})
const relationEditBusy = ref(false)

const showChange = ref(false)
const changeForm = reactive({
  changeType: 'AMOUNT',
  changeAmount: 0 as number | string,
  changeDate: new Date().toISOString().slice(0, 10),
  effectiveDate: '',
  beforeAmount: 0 as number | string,
  description: '',
})
const changeBusy = ref(false)

const rejectTarget = ref<ContractChange | null>(null)
const rejectReason = ref('')
const rejectBusy = ref(false)

const userMap = computed(() => new Map(users.value.map((user) => [user.id, user.displayName])))
const partyMap = computed(() => new Map(counterparties.value.map((row) => [row.id, row.name])))
const partyId = computed(() =>
  contract.value?.customerId ?? contract.value?.supplierId ?? null,
)
const allocatedTotal = computed(() =>
  linkedProjects.value.reduce((sum, row) => sum + Number(row.allocatedAmount ?? 0), 0),
)
const remaining = computed(() =>
  Number(contract.value?.currentAmount ?? 0) - allocatedTotal.value,
)
const afterAmount = computed(
  () => Number(changeForm.beforeAmount || 0) + Number(changeForm.changeAmount || 0),
)

const isOutsource = computed(() => contract.value?.contractType === 'OUTSOURCE')
const isContracting = computed(() => contract.value?.contractType === 'SALES')

function allocationOf(row: ContractRelation): number {
  if (row.allocatedAmount !== null && row.allocatedAmount !== undefined) {
    return Number(row.allocatedAmount)
  }
  return Number(row.allocatedRatio ?? 0) * Number(row.outsourcingAmount ?? 0)
}

const relationAllocatedTotal = computed(() =>
  linkedRelations.value.reduce((sum, row) => sum + allocationOf(row), 0),
)
const relationRemaining = computed(
  () => Number(contract.value?.currentAmount ?? 0) - relationAllocatedTotal.value,
)
const linkableSalesContracts = computed(() =>
  salesContracts.value.filter(
    (item) =>
      item.id !== contract.value?.id &&
      !linkedRelations.value.some((row) => row.contractingContractId === item.id),
  ),
)

const relationOptions = computed<Record<string, string>>(() => {
  const type = contract.value?.contractType
  const options: Record<string, string> = {}
  if (type === 'SALES') options.REVENUE_SOURCE = CONTRACT_RELATION_TYPES.REVENUE_SOURCE
  if (type === 'OUTSOURCE') options.OUTSOURCE_COST = CONTRACT_RELATION_TYPES.OUTSOURCE_COST
  if (type === 'PURCHASE') options.PURCHASE_COST = CONTRACT_RELATION_TYPES.PURCHASE_COST
  options.OTHER = CONTRACT_RELATION_TYPES.OTHER
  return options
})

const tabs = computed(() => {
  const list = [
    { key: 'basic', text: '基本信息' },
    { key: 'projects', text: '关联项目' },
    { key: 'relations', text: '关联合同' },
    { key: 'changes', text: '金额与变更' },
  ]
  if (contract.value?.contractType === 'SALES') {
    list.push({ key: 'execution', text: '执行情况' })
  }
  list.push({ key: 'milestones', text: '履约节点' })
  if (can('fund.view')) {
    list.push({ key: 'cash', text: '收付款' })
  }
  list.push({ key: 'files', text: '文件' })
  return list
})

const canMilestoneEdit = computed(
  () =>
    can('milestone.manage') &&
    contract.value?.contractStatus !== 'TERMINATED',
)

function normalizeTab() {
  if (tab.value === 'execution' && contract.value?.contractType !== 'SALES') {
    tab.value = 'basic'
  }
  if (tab.value === 'cash' && !can('fund.view')) {
    tab.value = 'basic'
  }
}

const transitions = computed(() => {
  const current = contract.value?.contractStatus
  const map: Record<string, string[]> = {
    DRAFT: ['ACTIVE', 'TERMINATED'],
    ACTIVE: ['SUSPENDED', 'COMPLETED', 'TERMINATED'],
    SUSPENDED: ['ACTIVE', 'COMPLETED', 'TERMINATED'],
    COMPLETED: ['TERMINATED'],
  }
  const list = map[current ?? ''] ?? []
  if (!can('contract.terminate')) return list.filter((status) => status !== 'TERMINATED')
  return list
})

function actionName(target: string): string {
  const names: Record<string, string> = {
    ACTIVE: contract.value?.contractStatus === 'DRAFT' ? '生效' : '恢复生效',
    SUSPENDED: '暂停合同',
    COMPLETED: '标记完成',
    TERMINATED: '终止合同',
  }
  return names[target] ?? target
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    contract.value = await contractApi.get(id)
    changeForm.beforeAmount = Number(contract.value.currentAmount)
    const jobs: Promise<unknown>[] = [
      contractApi.projects(id).then((rows) => (linkedProjects.value = rows)),
      contractApi.relations(id).then((rows) => (linkedRelations.value = rows)),
      contractApi.changes(id).then((rows) => (changes.value = rows)),
      projectApi.list({ size: 200 }).then((page) => (allProjects.value = page.items)),
      userApi.lookup().then((rows) => (users.value = rows)),
      counterpartyApi.list({ size: 200 }).then((page) => (counterparties.value = page.items)),
    ]
    if (contract.value?.contractType === 'OUTSOURCE') {
      jobs.push(
        contractApi
          .list({ type: 'SALES', size: 200 })
          .then((page) => (salesContracts.value = page.items)),
      )
    }
    await Promise.allSettled(jobs)
    normalizeTab()
  } catch (e) {
    error.value = e instanceof Error ? e.message : '合同加载失败'
  } finally {
    loading.value = false
  }
}

function setTab(next: string) {
  tab.value = next
  void router.replace({ query: { ...route.query, tab: next === 'basic' ? undefined : next } })
}

function openStatus(target: string) {
  statusTarget.value = target
  statusReason.value = ''
  showStatus.value = true
}

async function confirmStatus() {
  if (statusTarget.value === 'TERMINATED' && !statusReason.value.trim()) {
    toast('终止合同必须填写原因', 'error')
    return
  }
  statusBusy.value = true
  try {
    contract.value = await contractApi.changeStatus(
      id,
      statusTarget.value,
      statusReason.value.trim() || null,
      contract.value.version,
    )
    toast(`合同状态已更新为${label(CONTRACT_STATUS, contract.value.contractStatus)}`)
    showStatus.value = false
  } catch (e) {
    toast(e instanceof Error ? e.message : '状态更新失败', 'error')
  } finally {
    statusBusy.value = false
  }
}

async function addProject() {
  if (!projectForm.projectId) {
    toast('请选择项目', 'error')
    return
  }
  const amount = Number(projectForm.allocatedAmount)
  if (!Number.isFinite(amount) || amount < 0) {
    toast('请填写分配金额', 'error')
    return
  }
  projectBusy.value = true
  try {
    await contractApi.addProject(id, {
      projectId: projectForm.projectId,
      relationType: projectForm.relationType,
      allocatedAmount: amount,
      description: projectForm.description || null,
    })
    toast('项目已关联')
    projectForm.projectId = 0
    projectForm.allocatedAmount = ''
    projectForm.description = ''
    linkedProjects.value = await contractApi.projects(id)
  } catch (e) {
    toast(e instanceof Error ? e.message : '关联失败', 'error')
  } finally {
    projectBusy.value = false
  }
}

async function removeProject(projectId: number) {
  try {
    await contractApi.removeProject(id, projectId)
    toast('项目关联已移除')
    removingProject.value = null
    linkedProjects.value = await contractApi.projects(id)
  } catch (e) {
    toast(e instanceof Error ? e.message : '移除失败', 'error')
  }
}

function parseAllocation(
  amount: number | string,
  ratio: number | string,
  current: number,
): number | null {
  if (amount !== '') {
    const value = Number(amount)
    return Number.isFinite(value) && value >= 0 ? value : null
  }
  if (ratio !== '') {
    const value = Number(ratio)
    return Number.isFinite(value) && value >= 0 && value <= 1 ? value * current : null
  }
  return null
}

async function addRelation() {
  if (!relationForm.relatedContractId) {
    toast('请选择承揽合同', 'error')
    return
  }
  const current = Number(contract.value.currentAmount)
  const allocation = parseAllocation(
    relationForm.allocatedAmount,
    relationForm.allocatedRatio,
    current,
  )
  if (allocation === null) {
    toast('请填写分配金额或比例', 'error')
    return
  }
  if (relationAllocatedTotal.value + allocation > current) {
    toast('分配合计不得超过合同有效金额', 'error')
    return
  }
  relationBusy.value = true
  try {
    await contractApi.addRelation(id, {
      relatedContractId: relationForm.relatedContractId,
      allocatedAmount:
        relationForm.allocatedAmount === '' ? null : Number(relationForm.allocatedAmount),
      allocatedRatio:
        relationForm.allocatedRatio === '' ? null : Number(relationForm.allocatedRatio),
      description: relationForm.description || null,
    })
    toast('承揽合同已关联')
    relationForm.relatedContractId = 0
    relationForm.allocatedAmount = ''
    relationForm.allocatedRatio = ''
    relationForm.description = ''
    linkedRelations.value = await contractApi.relations(id)
    contract.value = await contractApi.get(id)
  } catch (e) {
    toast(e instanceof Error ? e.message : '关联失败', 'error')
  } finally {
    relationBusy.value = false
  }
}

function openRelationEdit(row: ContractRelation) {
  relationEdit.value = row
  relationEditForm.allocatedAmount =
    row.allocatedAmount === null || row.allocatedAmount === undefined
      ? ''
      : Number(row.allocatedAmount)
  relationEditForm.allocatedRatio =
    row.allocatedRatio === null || row.allocatedRatio === undefined
      ? ''
      : Number(row.allocatedRatio)
  relationEditForm.description = row.description ?? ''
}

async function saveRelationEdit() {
  const editing = relationEdit.value
  if (!editing) return
  const current = Number(contract.value.currentAmount)
  const allocation = parseAllocation(
    relationEditForm.allocatedAmount,
    relationEditForm.allocatedRatio,
    current,
  )
  if (allocation === null) {
    toast('请填写分配金额或比例', 'error')
    return
  }
  const others = linkedRelations.value
    .filter((row) => row.id !== editing.id)
    .reduce((sum, row) => sum + allocationOf(row), 0)
  if (others + allocation > current) {
    toast('分配合计不得超过合同有效金额', 'error')
    return
  }
  relationEditBusy.value = true
  try {
    await contractApi.updateRelation(id, editing.id, {
      allocatedAmount:
        relationEditForm.allocatedAmount === '' ? null : Number(relationEditForm.allocatedAmount),
      allocatedRatio:
        relationEditForm.allocatedRatio === '' ? null : Number(relationEditForm.allocatedRatio),
      description: relationEditForm.description || null,
    })
    toast('外委分配已更新')
    relationEdit.value = null
    linkedRelations.value = await contractApi.relations(id)
  } catch (e) {
    toast(e instanceof Error ? e.message : '保存失败', 'error')
  } finally {
    relationEditBusy.value = false
  }
}

async function removeRelation(row: ContractRelation) {
  try {
    await contractApi.removeRelation(id, row.id)
    toast('关联已解除')
    removingRelation.value = null
    linkedRelations.value = await contractApi.relations(id)
    contract.value = await contractApi.get(id)
  } catch (e) {
    toast(e instanceof Error ? e.message : '解除失败', 'error')
  }
}

function openChange() {
  changeForm.changeType = 'AMOUNT'
  changeForm.changeAmount = 0
  changeForm.changeDate = new Date().toISOString().slice(0, 10)
  changeForm.effectiveDate = ''
  changeForm.beforeAmount = Number(contract.value.currentAmount)
  changeForm.description = ''
  showChange.value = true
}

async function saveChange() {
  const amount = changeForm.changeType === 'AMOUNT' ? Number(changeForm.changeAmount) : 0
  if (!Number.isFinite(amount)) {
    toast('变更金额无效', 'error')
    return
  }
  if (changeForm.changeType === 'AMOUNT' && amount === 0) {
    toast('金额变更不能为 0', 'error')
    return
  }
  if (!changeForm.changeDate) {
    toast('请选择变更日期', 'error')
    return
  }
  changeBusy.value = true
  try {
    await contractApi.createChange(id, {
      changeType: changeForm.changeType,
      changeAmount: amount,
      changeDate: changeForm.changeDate,
      effectiveDate: changeForm.effectiveDate || null,
      beforeAmount: changeForm.changeType === 'AMOUNT' ? Number(changeForm.beforeAmount) : null,
      afterAmount: changeForm.changeType === 'AMOUNT' ? Number(afterAmount.value) : null,
      description: changeForm.description || null,
    })
    toast('变更已保存为草稿，提交后进入审核')
    showChange.value = false
    changes.value = await contractApi.changes(id)
  } catch (e) {
    toast(e instanceof Error ? e.message : '变更保存失败', 'error')
  } finally {
    changeBusy.value = false
  }
}

async function submitChange(change: ContractChange) {
  try {
    await contractApi.submitChange(id, change.id)
    toast('变更已提交审核')
    changes.value = await contractApi.changes(id)
  } catch (e) {
    toast(e instanceof Error ? e.message : '提交失败', 'error')
  }
}

async function approveChange(change: ContractChange) {
  try {
    await contractApi.approveChange(id, change.id)
    toast('变更已审核通过')
    changes.value = await contractApi.changes(id)
    contract.value = await contractApi.get(id)
  } catch (e) {
    toast(e instanceof Error ? e.message : '审核失败', 'error')
  }
}

function openReject(change: ContractChange) {
  rejectTarget.value = change
  rejectReason.value = ''
}

async function confirmReject() {
  if (!rejectTarget.value) return
  if (!rejectReason.value.trim()) {
    toast('请填写驳回原因', 'error')
    return
  }
  rejectBusy.value = true
  try {
    await contractApi.rejectChange(id, rejectTarget.value.id, rejectReason.value.trim())
    toast('变更已驳回')
    rejectTarget.value = null
    changes.value = await contractApi.changes(id)
  } catch (e) {
    toast(e instanceof Error ? e.message : '驳回失败', 'error')
  } finally {
    rejectBusy.value = false
  }
}

onMounted(load)
</script>

<template>
  <div>
    <RouterLink to="/contracts" class="back-link">← 返回合同列表</RouterLink>

    <div v-if="loading" class="loading-line">加载中…</div>
    <div v-else-if="error || !contract" class="card">
      <div class="empty">
        <strong>无法打开合同</strong>
        {{ error || '合同不存在或不在当前数据范围内' }}
        <div style="margin-top: 10px">
          <button class="btn" type="button" @click="load">重试</button>
        </div>
      </div>
    </div>

    <template v-else>
      <div class="detail-head">
        <div>
          <div class="detail-title">
            <h1>{{ contract.contractName }}</h1>
            <StatusTag
              :status="contract.contractStatus"
              :label="label(CONTRACT_STATUS, contract.contractStatus)"
            />
            <span class="tag tag-plain">{{ label(CONTRACT_TYPES, contract.contractType) }}</span>
            <span class="tag tag-plain">
              {{ label(CONTRACT_DIRECTIONS, contract.contractDirection) }}
            </span>
          </div>
          <div class="page-sub mono">{{ contract.contractCode }}</div>
        </div>
        <div class="actions">
          <button
            v-for="target in transitions"
            :key="target"
            class="btn"
            :class="{ 'btn-primary': target === 'ACTIVE', 'btn-danger': target === 'TERMINATED' }"
            type="button"
            @click="openStatus(target)"
          >
            {{ actionName(target) }}
          </button>
          <button
            v-if="can('contract.graph')"
            class="btn"
            type="button"
            @click="openGraph"
          >
            查看关联图
          </button>
          <button v-if="can('contract.update')" class="btn" type="button" @click="showEdit = true">
            编辑合同
          </button>
        </div>
      </div>

      <div class="summary-strip">
        <div class="summary-cell">
          <div class="k">原始金额</div>
          <div class="v"><MoneyText :value="contract.originalAmount" /></div>
        </div>
        <div class="summary-cell">
          <div class="k">有效金额</div>
          <div class="v"><MoneyText :value="contract.currentAmount" /></div>
        </div>
        <div class="summary-cell">
          <div class="k">已分配项目金额</div>
          <div class="v"><MoneyText :value="allocatedTotal" /></div>
        </div>
        <div class="summary-cell">
          <div class="k">剩余可分配</div>
          <div class="v"><MoneyText :value="remaining" /></div>
        </div>
        <div class="summary-cell">
          <div class="k">负责人</div>
          <div class="v small">{{ userMap.get(contract.ownerId) ?? `#${contract.ownerId}` }}</div>
        </div>
      </div>

      <section class="card">
        <div class="tabs">
          <button
            v-for="item in tabs"
            :key="item.key"
            class="tab"
            :class="{ active: tab === item.key }"
            type="button"
            @click="setTab(item.key)"
          >
            {{ item.text }}
          </button>
        </div>

        <div v-if="tab === 'basic'" class="tab-body">
          <div class="kv">
            <div>
              <div class="k">合同编号</div>
              <div class="v mono">{{ contract.contractCode }}</div>
            </div>
            <div>
              <div class="k">{{ contract.contractDirection === 'IN' ? '客户' : '供应商' }}</div>
              <div class="v">
                {{ partyId ? (partyMap.get(partyId) ?? `#${partyId}`) : '—' }}
              </div>
            </div>
            <div>
              <div class="k">合同类型</div>
              <div class="v">{{ label(CONTRACT_TYPES, contract.contractType) }}</div>
            </div>
            <div>
              <div class="k">税率状态</div>
              <div class="v">{{ label(TAX_STATUS, contract.taxStatus) }}</div>
            </div>
            <div>
              <div class="k">签订日期</div>
              <div class="v">{{ fmtDate(contract.signDate) }}</div>
            </div>
            <div>
              <div class="k">合同期间</div>
              <div class="v">{{ fmtDate(contract.startDate) }} → {{ fmtDate(contract.endDate) }}</div>
            </div>
            <div>
              <div class="k">创建时间</div>
              <div class="v">{{ fmtDateTime(contract.createdAt) }}</div>
            </div>
            <div>
              <div class="k">更新时间</div>
              <div class="v">{{ fmtDateTime(contract.updatedAt) }}</div>
            </div>
            <div v-if="contract.terminatedAt">
              <div class="k">终止时间</div>
              <div class="v">{{ fmtDateTime(contract.terminatedAt) }}</div>
            </div>
            <div v-if="contract.terminateReason" style="grid-column: 1 / -1">
              <div class="k">终止原因</div>
              <div class="v">{{ contract.terminateReason }}</div>
            </div>
            <div v-if="contract.remark" style="grid-column: 1 / -1">
              <div class="k">备注</div>
              <div class="v" style="white-space: pre-wrap">{{ contract.remark }}</div>
            </div>
          </div>

          <div class="inline-note" style="margin-top: 16px">
            {{
              contract.contractType === 'OUTSOURCE'
                ? '外委合同不强制关联项目，可不填；'
                : '合同生效前必须在「关联项目」中添加至少一个项目；'
            }}
            有效金额由原始金额与已审核通过的变更共同决定。
          </div>
          <div v-if="contract.unlinkedOutsource" class="inline-note warn" style="margin-top: 10px">
            该外委合同尚未关联承揽合同，请在「关联合同」页签补录。
          </div>
        </div>

        <div v-else-if="tab === 'projects'" class="tab-body">
          <div style="display: flex; justify-content: space-between; gap: 12px; flex-wrap: wrap">
            <div>
              <div class="card-title">项目关联与分配</div>
              <div class="card-hint">
                已分配 <MoneyText :value="allocatedTotal" />，剩余可分配
                <MoneyText :value="remaining" />
              </div>
            </div>
          </div>

          <div v-if="linkedProjects.length === 0" class="empty" style="padding: 26px">
            <strong>尚未关联项目</strong>
            {{
              contract.contractType === 'OUTSOURCE'
                ? '外委合同不强制关联项目，可以留空'
                : '合同至少关联一个项目后才能生效'
            }}
          </div>
          <div v-else class="table-wrap" style="margin-top: 12px">
            <table class="data">
              <thead>
                <tr>
                  <th>项目</th>
                  <th>关系</th>
                  <th class="num">分配金额</th>
                  <th>说明</th>
                  <th style="text-align: right">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in linkedProjects" :key="row.id">
                  <td>
                    <RouterLink :to="`/projects/${row.projectId}`" class="cell-main">
                      {{ row.projectName }}
                    </RouterLink>
                    <div class="cell-sub mono">{{ row.projectCode }}</div>
                  </td>
                  <td>{{ label(CONTRACT_RELATION_TYPES, row.relationType) }}</td>
                  <td class="num"><MoneyText :value="row.allocatedAmount" /></td>
                  <td class="cell-sub">{{ row.description || '—' }}</td>
                  <td>
                    <div class="row-actions">
                      <template v-if="can('contract.update')">
                        <template v-if="removingProject === row.projectId">
                          <button class="btn btn-sm btn-danger" type="button" @click="removeProject(row.projectId)">
                            确认移除
                          </button>
                          <button class="btn btn-sm" type="button" @click="removingProject = null">取消</button>
                        </template>
                        <button
                          v-else
                          class="btn btn-sm btn-ghost"
                          type="button"
                          @click="removingProject = row.projectId"
                        >
                          移除
                        </button>
                      </template>
                    </div>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <div v-if="can('contract.update') && contract.contractStatus !== 'TERMINATED'" class="form-grid" style="margin-top: 16px; align-items: end">
            <div class="field">
              <label>项目</label>
              <select v-model="projectForm.projectId" class="select">
                <option :value="0">选择项目</option>
                <option
                  v-for="project in allProjects.filter((p) => !linkedProjects.some((r) => r.projectId === p.id))"
                  :key="project.id"
                  :value="project.id"
                >
                  {{ project.projectName }}（{{ project.projectCode }}）
                </option>
              </select>
            </div>
            <div class="field">
              <label>关系类型</label>
              <select v-model="projectForm.relationType" class="select">
                <option v-for="(name, code) in relationOptions" :key="code" :value="code">{{ name }}</option>
              </select>
            </div>
            <div class="field">
              <label>分配金额</label>
              <input v-model="projectForm.allocatedAmount" class="input" type="number" min="0" step="0.01" />
            </div>
            <div class="field">
              <label>说明</label>
              <input v-model="projectForm.description" class="input" />
            </div>
            <div class="field">
              <button class="btn" type="button" :disabled="projectBusy" @click="addProject">
                {{ projectBusy ? '关联中…' : '关联项目' }}
              </button>
            </div>
          </div>
        </div>

        <div v-else-if="tab === 'relations'" class="tab-body">
          <div style="display: flex; justify-content: space-between; gap: 12px; flex-wrap: wrap">
            <div>
              <div class="card-title">合同关联</div>
              <div v-if="isOutsource" class="card-hint">
                外委合同关联承揽合同；可见已分配 <MoneyText :value="relationAllocatedTotal" />，剩余可分配
                <MoneyText :value="relationRemaining" />。列表只显示当前可见的承揽合同，合计以服务端全部关联校验为准。
              </div>
              <div v-else-if="isContracting" class="card-hint">
                只读展示；外委合同在自身详情中维护关联。可见外委合计
                <MoneyText :value="relationAllocatedTotal" />。
              </div>
              <div v-else class="card-hint">只有外委合同可以关联承揽合同。</div>
            </div>
          </div>

          <div v-if="linkedRelations.length === 0" class="empty" style="padding: 26px">
            <strong>{{ isOutsource ? '尚未关联承揽合同' : '暂无关联外委合同' }}</strong>
            <template v-if="isOutsource">新建外委合同时应关联承揽合同；也可在此补录。</template>
            <template v-else>外委合同在自身详情中建立关联后，这里会显示。</template>
          </div>
          <div v-else class="table-wrap" style="margin-top: 12px">
            <table class="data" style="min-width: 820px">
              <thead>
                <tr>
                  <th>{{ isOutsource ? '承揽合同' : '外委合同' }}</th>
                  <th v-if="!isOutsource" class="num">外委合同金额</th>
                  <th class="num">分配金额</th>
                  <th class="num">分配比例</th>
                  <th>说明</th>
                  <th v-if="isOutsource" style="text-align: right">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in linkedRelations" :key="row.id">
                  <td>
                    <RouterLink
                      v-if="isOutsource"
                      :to="`/contracts/${row.contractingContractId}`"
                      class="cell-main"
                    >
                      {{ row.contractingContractName }}
                    </RouterLink>
                    <RouterLink
                      v-else
                      :to="`/contracts/${row.outsourcingContractId}`"
                      class="cell-main"
                    >
                      {{ row.outsourcingContractName }}
                    </RouterLink>
                    <div class="cell-sub mono">
                      {{ isOutsource ? row.contractingContractCode : row.outsourcingContractCode }}
                    </div>
                  </td>
                  <td v-if="!isOutsource" class="num">
                    <MoneyText :value="row.outsourcingAmount" />
                  </td>
                  <td class="num"><MoneyText :value="allocationOf(row)" /></td>
                  <td class="num">
                    {{
                      row.allocatedRatio === null || row.allocatedRatio === undefined
                        ? '—'
                        : `${(Number(row.allocatedRatio) * 100).toFixed(2)}%`
                    }}
                  </td>
                  <td class="cell-sub">{{ row.description || '—' }}</td>
                  <td v-if="isOutsource">
                    <div class="row-actions">
                      <template
                        v-if="can('contract.update') && contract.contractStatus !== 'TERMINATED'"
                      >
                        <button class="btn btn-sm btn-ghost" type="button" @click="openRelationEdit(row)">
                          编辑
                        </button>
                        <template v-if="removingRelation === row.id">
                          <button class="btn btn-sm btn-danger" type="button" @click="removeRelation(row)">
                            确认解除
                          </button>
                          <button class="btn btn-sm" type="button" @click="removingRelation = null">
                            取消
                          </button>
                        </template>
                        <button
                          v-else
                          class="btn btn-sm btn-ghost"
                          type="button"
                          @click="removingRelation = row.id"
                        >
                          解除
                        </button>
                      </template>
                    </div>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <template v-if="isOutsource">
            <div
              v-if="can('contract.update') && contract.contractStatus !== 'TERMINATED'"
              class="form-grid"
              style="margin-top: 16px; align-items: end"
            >
              <div class="field">
                <label>承揽合同</label>
                <select v-model="relationForm.relatedContractId" class="select">
                  <option :value="0">选择承揽合同</option>
                  <option v-for="item in linkableSalesContracts" :key="item.id" :value="item.id">
                    {{ item.contractCode }} {{ item.contractName }}
                  </option>
                </select>
              </div>
              <div class="field">
                <label>分配金额</label>
                <input
                  v-model="relationForm.allocatedAmount"
                  class="input"
                  type="number"
                  min="0"
                  step="0.01"
                />
              </div>
              <div class="field">
                <label>分配比例</label>
                <input
                  v-model="relationForm.allocatedRatio"
                  class="input"
                  type="number"
                  min="0"
                  max="1"
                  step="0.000001"
                  placeholder="0-1"
                />
              </div>
              <div class="field">
                <label>说明</label>
                <input v-model="relationForm.description" class="input" maxlength="500" />
              </div>
              <div class="field">
                <button class="btn" type="button" :disabled="relationBusy" @click="addRelation">
                  {{ relationBusy ? '关联中…' : '关联承揽合同' }}
                </button>
              </div>
            </div>
            <div class="inline-note" style="margin-top: 16px">
              分配金额优先；只填比例时按外委合同有效金额折算；合计不得超过有效金额。
            </div>
          </template>
        </div>

        <div v-else-if="tab === 'changes'" class="tab-body">
          <div style="display: flex; justify-content: space-between; gap: 12px; flex-wrap: wrap">
            <div>
              <div class="card-title">合同变更</div>
              <div class="card-hint">金额变更需提交并由他人审核；补充协议按变更类型 SUPPLEMENT 记录。</div>
            </div>
            <button
              v-if="can('contract.change') && contract.contractStatus !== 'TERMINATED'"
              class="btn btn-primary"
              type="button"
              @click="openChange"
            >
              录入变更
            </button>
          </div>

          <div v-if="changes.length === 0" class="empty" style="padding: 26px">
            <strong>暂无变更</strong>
            合同金额或条款调整在此记录
          </div>
          <div v-else class="table-wrap" style="margin-top: 12px">
            <table class="data" style="min-width: 860px">
              <thead>
                <tr>
                  <th>#</th>
                  <th>类型</th>
                  <th class="num">变更金额</th>
                  <th>变更前 → 变更后</th>
                  <th>变更日期</th>
                  <th>状态</th>
                  <th style="text-align: right">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="change in changes" :key="change.id">
                  <td class="mono">{{ change.changeNo }}</td>
                  <td>
                    {{ label(CHANGE_TYPES, change.changeType) }}
                    <div v-if="change.description" class="cell-sub">{{ change.description }}</div>
                  </td>
                  <td class="num"><MoneyText :value="change.changeAmount" /></td>
                  <td class="cell-sub">
                    <template v-if="change.changeType === 'AMOUNT'">
                      <MoneyText :value="change.beforeAmount" /> →
                      <MoneyText :value="change.afterAmount" />
                    </template>
                    <template v-else>—</template>
                  </td>
                  <td class="cell-sub">{{ fmtDate(change.changeDate) }}</td>
                  <td>
                    <StatusTag :status="change.status" :label="label(CHANGE_STATUS, change.status)" />
                  </td>
                  <td>
                    <div class="row-actions">
                      <button
                        v-if="change.status === 'DRAFT' && can('contract.change')"
                        class="btn btn-sm"
                        type="button"
                        @click="submitChange(change)"
                      >
                        提交审核
                      </button>
                      <template v-if="change.status === 'SUBMITTED' && can('approve.contract_change')">
                        <button
                          v-if="change.submittedBy !== auth.user?.id"
                          class="btn btn-sm btn-primary"
                          type="button"
                          @click="approveChange(change)"
                        >
                          通过
                        </button>
                        <button class="btn btn-sm btn-danger" type="button" @click="openReject(change)">
                          驳回
                        </button>
                      </template>
                      <span
                        v-if="change.status === 'REJECTED' && change.rejectReason"
                        class="cell-sub"
                        :title="change.rejectReason"
                      >
                        已驳回
                      </span>
                    </div>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <ContractExecutionPanel v-else-if="tab === 'execution'" :contract-id="id" />
        <MilestonePanel
          v-else-if="tab === 'milestones'"
          :contract-id="id"
          :contract-type="contract.contractType"
          :can-edit="canMilestoneEdit"
        />
        <CashPanel v-else-if="tab === 'cash'" :contract-id="id" :contract="contract" />

        <div v-else-if="tab === 'files'" class="tab-body">
          <AttachmentPanel
            biz-type="CONTRACT"
            :biz-id="contract.id"
            :can-edit="can('contract.update') && can('attachment.upload')"
          />
        </div>
      </section>

      <ContractFormModal
        :open="showEdit"
        :contract="contract"
        @close="showEdit = false"
        @saved="load"
      />

      <Modal
        :open="showStatus"
        :title="`${actionName(statusTarget)} - ${contract.contractName}`"
        @close="showStatus = false"
      >
        <p class="page-sub" style="margin-bottom: 12px">
          当前状态：{{ label(CONTRACT_STATUS, contract.contractStatus) }} →
          目标状态：{{ label(CONTRACT_STATUS, statusTarget) }}
        </p>
        <div
          v-if="statusTarget === 'ACTIVE' && contract.contractType !== 'OUTSOURCE' && linkedProjects.length === 0"
          class="form-error"
          style="margin-bottom: 12px"
        >
          合同生效前必须至少关联一个项目（外委合同除外）。
        </div>
        <div class="field">
          <label>{{ statusTarget === 'TERMINATED' ? '终止原因（必填）' : '原因 / 备注（选填）' }}</label>
          <textarea v-model="statusReason" class="input" maxlength="500" />
        </div>
        <div v-if="statusTarget === 'TERMINATED'" class="inline-note warn" style="margin-top: 12px">
          终止后不能新增变更、成本、收入与结算；合同收付款仍可作为财务例外继续登记。
        </div>
        <template #footer>
          <button class="btn" type="button" @click="showStatus = false">取消</button>
          <button class="btn btn-primary" type="button" :disabled="statusBusy" @click="confirmStatus">
            {{ statusBusy ? '提交中…' : '确认' }}
          </button>
        </template>
      </Modal>

      <Modal :open="showChange" title="录入合同变更" wide @close="showChange = false">
        <div class="form-grid">
          <div class="field">
            <label>变更类型</label>
            <select v-model="changeForm.changeType" class="select">
              <option v-for="(name, code) in CHANGE_TYPES" :key="code" :value="code">{{ name }}</option>
            </select>
          </div>
          <div class="field">
            <label>变更日期</label>
            <input v-model="changeForm.changeDate" class="input" type="date" />
          </div>
          <div class="field">
            <label>生效日期</label>
            <input v-model="changeForm.effectiveDate" class="input" type="date" />
          </div>
          <div class="field">
            <label>变更金额{{ changeForm.changeType === 'AMOUNT' ? '' : '（非金额变更必须为 0）' }}</label>
            <input
              v-model="changeForm.changeAmount"
              class="input"
              type="number"
              step="0.01"
              :disabled="changeForm.changeType !== 'AMOUNT'"
            />
          </div>
          <template v-if="changeForm.changeType === 'AMOUNT'">
            <div class="field">
              <label>变更前金额</label>
              <input v-model="changeForm.beforeAmount" class="input" type="number" step="0.01" />
            </div>
            <div class="field">
              <label>变更后金额（自动计算）</label>
              <input class="input" :value="Number(afterAmount).toFixed(2)" disabled />
            </div>
          </template>
          <div class="field full">
            <label>说明</label>
            <textarea v-model="changeForm.description" class="input" maxlength="2000" />
          </div>
        </div>
        <div class="inline-note" style="margin-top: 14px">
          保存后为草稿；提交审核后，审核人不能是提交人。审核通过后合同有效金额立即更新。
        </div>
        <template #footer>
          <button class="btn" type="button" @click="showChange = false">取消</button>
          <button class="btn btn-primary" type="button" :disabled="changeBusy" @click="saveChange">
            {{ changeBusy ? '保存中…' : '保存变更' }}
          </button>
        </template>
      </Modal>

      <Modal :open="relationEdit !== null" title="编辑外委分配" @close="relationEdit = null">
        <div class="form-grid">
          <div class="field">
            <label>分配金额</label>
            <input
              v-model="relationEditForm.allocatedAmount"
              class="input"
              type="number"
              min="0"
              step="0.01"
            />
          </div>
          <div class="field">
            <label>分配比例</label>
            <input
              v-model="relationEditForm.allocatedRatio"
              class="input"
              type="number"
              min="0"
              max="1"
              step="0.000001"
              placeholder="0-1"
            />
          </div>
          <div class="field full">
            <label>说明</label>
            <textarea v-model="relationEditForm.description" class="input" maxlength="500" />
          </div>
        </div>
        <div class="inline-note" style="margin-top: 14px">
          分配金额优先；只填比例时按外委合同有效金额折算；合计不得超过有效金额。
        </div>
        <template #footer>
          <button class="btn" type="button" @click="relationEdit = null">取消</button>
          <button class="btn btn-primary" type="button" :disabled="relationEditBusy" @click="saveRelationEdit">
            {{ relationEditBusy ? '保存中…' : '保存' }}
          </button>
        </template>
      </Modal>

      <Modal
        :open="!!rejectTarget"
        title="驳回合同变更"
        @close="rejectTarget = null"
      >
        <div class="field">
          <label>驳回原因</label>
          <textarea v-model="rejectReason" class="input" maxlength="500" />
        </div>
        <template #footer>
          <button class="btn" type="button" @click="rejectTarget = null">取消</button>
          <button class="btn btn-danger" type="button" :disabled="rejectBusy" @click="confirmReject">
            {{ rejectBusy ? '提交中…' : '确认驳回' }}
          </button>
        </template>
      </Modal>
    </template>
  </div>
</template>
