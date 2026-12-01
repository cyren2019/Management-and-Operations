<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { contractApi, counterpartyApi, userApi } from '../api'
import { ApiError } from '../api/http'
import type { Contract, Counterparty, UserLookup } from '../api/types'
import Modal from './Modal.vue'
import { auth } from '../stores/auth'
import { CONTRACT_DIRECTIONS, CONTRACT_TYPES, TAX_STATUS } from '../lib/labels'
import { toast } from '../stores/toast'

const props = defineProps<{
  open: boolean
  contract: Contract | null
}>()

const emit = defineEmits<{ close: []; saved: [contract: Contract] }>()

interface RelationDraft {
  relatedContractId: number | null
  allocatedAmount: number | string
  allocatedRatio: number | string
  description: string
}

const users = ref<UserLookup[]>([])
const customers = ref<Counterparty[]>([])
const suppliers = ref<Counterparty[]>([])
const salesContracts = ref<Contract[]>([])
const saving = ref(false)
const error = ref('')

const form = reactive({
  contractName: '',
  contractType: 'SALES',
  contractDirection: 'IN',
  customerId: null as number | null,
  supplierId: null as number | null,
  signDate: '',
  startDate: '',
  endDate: '',
  originalAmount: 0 as number | string,
  taxStatus: 'UNCONFIRMED',
  ownerId: auth.user?.id ?? 0,
  remark: '',
  version: 0,
  relations: [] as RelationDraft[],
})

const isCreatingOutsource = computed(
  () => !props.contract && form.contractType === 'OUTSOURCE',
)

async function loadOptions() {
  const jobs: Promise<unknown>[] = [userApi.lookup().then((rows) => (users.value = rows))]
  jobs.push(
    counterpartyApi
      .list({ role: 'customer', status: 'ACTIVE', size: 200 })
      .then((page) => (customers.value = page.items)),
  )
  jobs.push(
    counterpartyApi
      .list({ role: 'supplier', status: 'ACTIVE', size: 200 })
      .then((page) => (suppliers.value = page.items)),
  )
  jobs.push(
    contractApi.list({ type: 'SALES', size: 200 }).then((page) => (salesContracts.value = page.items)),
  )
  await Promise.allSettled(jobs)
}

function reset() {
  const contract = props.contract
  error.value = ''
  form.contractName = contract?.contractName ?? ''
  form.contractType = contract?.contractType ?? 'SALES'
  form.contractDirection = contract?.contractDirection ?? 'IN'
  form.customerId = contract?.customerId ?? null
  form.supplierId = contract?.supplierId ?? null
  form.signDate = contract?.signDate ?? ''
  form.startDate = contract?.startDate ?? ''
  form.endDate = contract?.endDate ?? ''
  form.originalAmount = contract ? Number(contract.originalAmount) : 0
  form.taxStatus = contract?.taxStatus ?? 'UNCONFIRMED'
  form.ownerId = contract?.ownerId ?? auth.user?.id ?? 0
  form.remark = contract?.remark ?? ''
  form.version = contract?.version ?? 0
  form.relations = []
  if (!contract && form.contractType === 'OUTSOURCE') ensureRelationRow()
}

function ensureRelationRow() {
  if (form.relations.length === 0) {
    form.relations.push({
      relatedContractId: null,
      allocatedAmount: '',
      allocatedRatio: '',
      description: '',
    })
  }
}

function addRelationRow() {
  form.relations.push({
    relatedContractId: null,
    allocatedAmount: '',
    allocatedRatio: '',
    description: '',
  })
}

function removeRelationRow(index: number) {
  form.relations.splice(index, 1)
  if (isCreatingOutsource.value) ensureRelationRow()
}

function relationOptionsFor(row: RelationDraft) {
  return salesContracts.value.filter(
    (item) =>
      item.id !== props.contract?.id &&
      !form.relations.some((other) => other !== row && other.relatedContractId === item.id),
  )
}

function onRelationTarget(row: RelationDraft) {
  if (!row.relatedContractId) return
  if (form.relations.length === 1 && row.allocatedAmount === '' && row.allocatedRatio === '') {
    row.allocatedAmount = form.originalAmount
  }
}

function relationAllocation(row: RelationDraft): number | null {
  if (row.allocatedAmount !== '') {
    const amount = Number(row.allocatedAmount)
    if (Number.isFinite(amount) && amount >= 0) return amount
    return null
  }
  if (row.allocatedRatio !== '') {
    const ratio = Number(row.allocatedRatio)
    const current = Number(form.originalAmount)
    if (Number.isFinite(ratio) && ratio >= 0 && ratio <= 1 && Number.isFinite(current)) {
      return ratio * current
    }
    return null
  }
  return null
}

function applyTypeDirection() {
  if (form.contractType === 'SALES') form.contractDirection = 'IN'
  else if (form.contractType === 'OUTSOURCE' || form.contractType === 'PURCHASE') {
    form.contractDirection = 'OUT'
  }
  if (form.contractDirection === 'IN') form.supplierId = null
  else form.customerId = null
  if (isCreatingOutsource.value) ensureRelationRow()
  else form.relations = []
}

watch(
  () => [props.open, props.contract],
  ([open]) => {
    if (open) {
      reset()
      void loadOptions()
    }
  },
  { immediate: true },
)

watch(() => form.contractType, applyTypeDirection)
watch(() => form.contractDirection, applyTypeDirection)

async function save() {
  error.value = ''
  if (!form.contractName.trim()) {
    error.value = '请填写合同名称'
    return
  }
  if (!form.ownerId) {
    error.value = '请选择负责人'
    return
  }
  if (form.contractDirection === 'IN' && !form.customerId) {
    error.value = '收入合同必须选择客户'
    return
  }
  if (form.contractDirection === 'OUT' && !form.supplierId) {
    error.value = '支出合同必须选择供应商'
    return
  }
  const amount = Number(form.originalAmount)
  if (!Number.isFinite(amount) || amount < 0) {
    error.value = '原始金额不能为负数'
    return
  }
  if (isCreatingOutsource.value) {
    if (form.relations.length === 0) {
      error.value = '外委合同必须关联至少一份承揽合同'
      return
    }
    let total = 0
    for (const row of form.relations) {
      if (!row.relatedContractId) {
        error.value = '请为每条关联选择承揽合同'
        return
      }
      const allocation = relationAllocation(row)
      if (allocation === null) {
        error.value = '每条关联必须填写分配金额或比例'
        return
      }
      total += allocation
    }
    if (total > amount) {
      error.value = '外委分配合计不得超过原始金额'
      return
    }
  }

  saving.value = true
  const body: Record<string, unknown> = {
    contractName: form.contractName.trim(),
    contractType: form.contractType,
    contractDirection: form.contractDirection,
    customerId: form.contractDirection === 'IN' ? form.customerId : null,
    supplierId: form.contractDirection === 'OUT' ? form.supplierId : null,
    signDate: form.signDate || null,
    startDate: form.startDate || null,
    endDate: form.endDate || null,
    originalAmount: amount,
    taxStatus: form.taxStatus,
    ownerId: form.ownerId,
    remark: form.remark || null,
  }
  if (isCreatingOutsource.value) {
    body.relations = form.relations.map((row) => ({
      relatedContractId: row.relatedContractId,
      allocatedAmount: row.allocatedAmount === '' ? null : Number(row.allocatedAmount),
      allocatedRatio: row.allocatedRatio === '' ? null : Number(row.allocatedRatio),
      description: row.description || null,
    }))
  }
  try {
    let saved: Contract
    if (props.contract) {
      body.version = form.version
      saved = await contractApi.update(props.contract.id, body)
      toast('合同已更新')
    } else {
      saved = await contractApi.create(body)
      toast('合同已创建为草稿，关联项目后方可生效')
    }
    emit('saved', saved)
    emit('close')
  } catch (e) {
    if (e instanceof ApiError && e.fieldErrors.length > 0) {
      error.value = e.fieldErrors.map((item) => item.message).join('；')
    } else {
      error.value = e instanceof Error ? e.message : '保存失败'
    }
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <Modal
    :open="open"
    :title="contract ? '编辑合同' : '新建合同'"
    wide
    @close="emit('close')"
  >
    <div class="form-grid">
      <div class="field full">
        <label>合同名称</label>
        <input v-model="form.contractName" class="input" maxlength="200" />
      </div>

      <div class="field">
        <label>合同类型</label>
        <select
          v-model="form.contractType"
          class="select"
          :disabled="!!contract && contract.contractStatus !== 'DRAFT'"
        >
          <option v-for="(name, code) in CONTRACT_TYPES" :key="code" :value="code">{{ name }}</option>
        </select>
        <span class="hint">非草稿合同类型与方向不可修改</span>
      </div>

      <div class="field">
        <label>方向</label>
        <select v-model="form.contractDirection" class="select" :disabled="form.contractType !== 'OTHER'">
          <option v-for="(name, code) in CONTRACT_DIRECTIONS" :key="code" :value="code">{{ name }}</option>
        </select>
      </div>

      <div v-if="form.contractDirection === 'IN'" class="field">
        <label>客户</label>
        <select v-model="form.customerId" class="select">
          <option :value="null">选择客户</option>
          <option v-for="item in customers" :key="item.id" :value="item.id">{{ item.name }}</option>
        </select>
      </div>
      <div v-else class="field">
        <label>供应商</label>
        <select v-model="form.supplierId" class="select">
          <option :value="null">选择供应商</option>
          <option v-for="item in suppliers" :key="item.id" :value="item.id">{{ item.name }}</option>
        </select>
      </div>

      <div class="field">
        <label>负责人</label>
        <select v-model="form.ownerId" class="select">
          <option v-for="user in users" :key="user.id" :value="user.id">
            {{ user.displayName }}（{{ user.username }}）
          </option>
        </select>
      </div>

      <div class="field">
        <label>原始金额</label>
        <input v-model="form.originalAmount" class="input" type="number" min="0" step="0.01" />
        <span class="hint">有效金额 = 原始金额 + 已审核变更</span>
      </div>

      <div class="field">
        <label>税率状态</label>
        <select v-model="form.taxStatus" class="select">
          <option v-for="(name, code) in TAX_STATUS" :key="code" :value="code">{{ name }}</option>
        </select>
      </div>

      <div class="field">
        <label>签订日期</label>
        <input v-model="form.signDate" class="input" type="date" />
      </div>
      <div class="field">
        <label>开始日期</label>
        <input v-model="form.startDate" class="input" type="date" />
      </div>
      <div class="field">
        <label>结束日期</label>
        <input v-model="form.endDate" class="input" type="date" />
      </div>

      <div v-if="isCreatingOutsource" class="field full">
        <label>关联承揽合同</label>
        <div
          v-for="(row, index) in form.relations"
          :key="index"
          style="
            display: grid;
            grid-template-columns: minmax(180px, 1.6fr) minmax(120px, 1fr) minmax(120px, 1fr) minmax(140px, 1.2fr) auto;
            gap: 8px;
            align-items: center;
            margin-bottom: 8px;
          "
        >
          <select v-model="row.relatedContractId" class="select" @change="onRelationTarget(row)">
            <option :value="null">选择承揽合同</option>
            <option v-for="item in relationOptionsFor(row)" :key="item.id" :value="item.id">
              {{ item.contractCode }} {{ item.contractName }}
            </option>
          </select>
          <input
            v-model="row.allocatedAmount"
            class="input"
            type="number"
            min="0"
            step="0.01"
            placeholder="分配金额"
          />
          <input
            v-model="row.allocatedRatio"
            class="input"
            type="number"
            min="0"
            max="1"
            step="0.000001"
            placeholder="分配比例 0-1"
          />
          <input v-model="row.description" class="input" maxlength="500" placeholder="说明" />
          <button
            class="btn btn-sm btn-ghost"
            type="button"
            :disabled="form.relations.length <= 1"
            @click="removeRelationRow(index)"
          >
            移除
          </button>
        </div>
        <div style="display: flex; gap: 8px; align-items: center; margin-top: 8px">
          <button class="btn btn-sm" type="button" @click="addRelationRow">添加承揽合同</button>
          <span class="hint">至少一条；金额优先，只填比例时按原始金额折算；合计不得超过原始金额。</span>
        </div>
      </div>

      <div class="field full">
        <label>备注</label>
        <textarea v-model="form.remark" class="input" maxlength="2000" />
      </div>
    </div>

    <div v-if="error" class="form-error" style="margin-top: 14px">{{ error }}</div>

    <template #footer>
      <button class="btn" type="button" @click="emit('close')">取消</button>
      <button class="btn btn-primary" type="button" :disabled="saving" @click="save">
        {{ saving ? '保存中…' : '保存' }}
      </button>
    </template>
  </Modal>
</template>
