<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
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

const users = ref<UserLookup[]>([])
const customers = ref<Counterparty[]>([])
const suppliers = ref<Counterparty[]>([])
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
})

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
}

function applyTypeDirection() {
  if (form.contractType === 'SALES') form.contractDirection = 'IN'
  else if (form.contractType === 'OUTSOURCE' || form.contractType === 'PURCHASE') {
    form.contractDirection = 'OUT'
  }
  if (form.contractDirection === 'IN') form.supplierId = null
  else form.customerId = null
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
