<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { cashApi, contractApi, milestoneApi } from '../api'
import type {
  CashRecord,
  CashSummary,
  Contract,
  ContractProject,
  Milestone,
} from '../api/types'
import Modal from './Modal.vue'
import MoneyText from './MoneyText.vue'
import StatusTag from './StatusTag.vue'
import { can } from '../stores/auth'
import { toast } from '../stores/toast'
import { fmtDate } from '../lib/format'
import { CASH_STATUS, CASH_TYPES, MILESTONE_TYPES, label } from '../lib/labels'

const props = defineProps<{
  contractId: number
  contract: Contract
}>()

const rows = ref<CashRecord[]>([])
const projects = ref<ContractProject[]>([])
const milestones = ref<Milestone[]>([])
const summary = ref<CashSummary>({ totalIn: 0, totalOut: 0 })
const loading = ref(true)
const error = ref('')

const showForm = ref(false)
const editing = ref<CashRecord | null>(null)
const busy = ref(false)
const form = reactive({
  projectId: 0,
  milestoneId: 0,
  cashType: 'CONTRACT',
  amount: '' as number | string,
  transactionDate: '',
  paymentMethod: '',
  description: '',
})

const voidTarget = ref<CashRecord | null>(null)
const voidReason = ref('')
const voidBusy = ref(false)

const reverseTarget = ref<CashRecord | null>(null)
const reverseReason = ref('')
const reverseDate = ref('')
const reverseBusy = ref(false)

const canCreate = computed(() => can('cash.create'))
const canUpdate = computed(() => can('cash.update'))
const canVoid = computed(() => can('cash.void'))
const directionLabel = computed(() => (props.contract.contractDirection === 'IN' ? '回款' : '付款'))
const isOutsource = computed(() => props.contract.contractType === 'OUTSOURCE')
const remainingPayable = computed(() =>
  Math.max(Number(props.contract.currentAmount) - Number(summary.value.totalOut), 0),
)

function today() {
  const date = new Date()
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(
    date.getDate(),
  ).padStart(2, '0')}`
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [page, projectRows, milestoneRows, summaryRow] = await Promise.all([
      cashApi.list({ contractId: props.contractId, page: 1, size: 200 }),
      contractApi.projects(props.contractId),
      milestoneApi.list(props.contractId),
      cashApi.summary(props.contractId),
    ])
    rows.value = page.items
    projects.value = projectRows
    milestones.value = milestoneRows
    summary.value = summaryRow
  } catch (e) {
    error.value = e instanceof Error ? e.message : '收付款加载失败'
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editing.value = null
  form.projectId = projects.value.length === 1 ? projects.value[0].projectId : 0
  form.milestoneId = 0
  form.cashType = 'CONTRACT'
  form.amount = ''
  form.transactionDate = today()
  form.paymentMethod = ''
  form.description = ''
  showForm.value = true
}

function openEdit(row: CashRecord) {
  editing.value = row
  form.projectId = row.projectId ?? 0
  form.milestoneId = row.milestoneId ?? 0
  form.cashType = row.cashType
  form.amount = row.amount
  form.transactionDate = row.transactionDate
  form.paymentMethod = row.paymentMethod ?? ''
  form.description = row.description ?? ''
  showForm.value = true
}

async function save() {
  const amount = Number(form.amount)
  if (!Number.isFinite(amount) || amount <= 0) {
    toast('请填写大于 0 的金额', 'error')
    return
  }
  if (!form.transactionDate) {
    toast('请选择业务日期', 'error')
    return
  }
  if (projects.value.length > 1 && !form.projectId) {
    toast('多项目合同的收付款必须选择项目', 'error')
    return
  }
  busy.value = true
  const body = {
    projectId: form.projectId || null,
    milestoneId: form.milestoneId || null,
    cashType: form.cashType,
    amount,
    transactionDate: form.transactionDate,
    paymentMethod: form.paymentMethod || null,
    description: form.description || null,
  }
  try {
    if (editing.value) {
      await cashApi.update(editing.value.id, {
        ...body,
        version: editing.value.version,
      })
      toast('收付款已更新')
    } else {
      await cashApi.create({ ...body, contractId: props.contractId })
      toast('收付款已登记')
    }
    showForm.value = false
    await load()
  } catch (e) {
    toast(e instanceof Error ? e.message : '保存失败', 'error')
  } finally {
    busy.value = false
  }
}

function openVoid(row: CashRecord) {
  voidTarget.value = row
  voidReason.value = ''
}

async function confirmVoid() {
  const target = voidTarget.value
  if (!target) return
  if (!voidReason.value.trim()) {
    toast('请填写作废原因', 'error')
    return
  }
  voidBusy.value = true
  try {
    await cashApi.void(target.id, {
      reason: voidReason.value.trim(),
      version: target.version,
    })
    toast('收付款已作废')
    voidTarget.value = null
    await load()
  } catch (e) {
    toast(e instanceof Error ? e.message : '作废失败', 'error')
  } finally {
    voidBusy.value = false
  }
}

function openReverse(row: CashRecord) {
  reverseTarget.value = row
  reverseReason.value = ''
  reverseDate.value = today()
}

async function confirmReverse() {
  const target = reverseTarget.value
  if (!target) return
  if (!reverseReason.value.trim()) {
    toast('请填写红冲原因', 'error')
    return
  }
  reverseBusy.value = true
  try {
    await cashApi.reverse(target.id, {
      reason: reverseReason.value.trim(),
      transactionDate: reverseDate.value || null,
    })
    toast('红冲记录已生成')
    reverseTarget.value = null
    await load()
  } catch (e) {
    toast(e instanceof Error ? e.message : '红冲失败', 'error')
  } finally {
    reverseBusy.value = false
  }
}

function canEditRow(row: CashRecord) {
  return canUpdate.value && row.status === 'ACTIVE' && !row.reversalOfId && !row.opening
}

function canReverseRow(row: CashRecord) {
  return (
    canCreate.value &&
    row.status === 'ACTIVE' &&
    !row.reversalOfId &&
    !row.opening &&
    Number(row.amount) > 0
  )
}

onMounted(load)
</script>

<template>
  <div class="tab-body">
    <div style="display: flex; justify-content: space-between; gap: 12px; flex-wrap: wrap">
      <div>
        <div class="card-title">收付款</div>
        <div class="card-hint">
          实际资金流水，方向由合同类型带出（当前为{{ directionLabel }}）。收付款不等于收入确认或成本。
        </div>
      </div>
      <button v-if="canCreate" class="btn btn-primary" type="button" @click="openCreate">
        登记{{ directionLabel }}
      </button>
    </div>

    <div v-if="isOutsource" class="inline-note" style="margin-top: 12px; margin-bottom: 10px">
      累计已付 <MoneyText :value="summary.totalOut" /> / 合同有效金额
      <MoneyText :value="contract.currentAmount" />，剩余可付
      <MoneyText :value="remainingPayable" />。累计付款不得超过有效金额（含期初、红冲净额，作废排除）。
    </div>
    <div v-else class="inline-note" style="margin-top: 12px; margin-bottom: 10px">
      累计{{ directionLabel }}
      <MoneyText
        :value="contract.contractDirection === 'IN' ? summary.totalIn : summary.totalOut"
      />
    </div>

    <div v-if="loading" class="loading-line">加载中…</div>
    <div v-else-if="error" class="empty">
      <strong>收付款加载失败</strong>
      {{ error }}
      <div style="margin-top: 10px">
        <button class="btn" type="button" @click="load">重试</button>
      </div>
    </div>
    <div v-else-if="rows.length === 0" class="empty" style="padding: 30px">
      <strong>暂无{{ directionLabel }}记录</strong>
      登记实际收付款后，合同执行视图才有实际数据
    </div>
    <div v-else class="table-wrap" style="margin-top: 14px">
      <table class="data" style="min-width: 940px">
        <thead>
          <tr>
            <th>日期</th>
            <th>流水号</th>
            <th>方向</th>
            <th>类型</th>
            <th>项目</th>
            <th>往来单位</th>
            <th class="num">金额</th>
            <th>状态</th>
            <th>说明</th>
            <th style="text-align: right">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in rows" :key="row.id">
            <td class="cell-sub">{{ fmtDate(row.transactionDate) }}</td>
            <td class="mono">
              {{ row.cashCode }}
              <span v-if="row.opening" class="tag tag-plain">期初</span>
              <span v-if="row.reversalOfId" class="tag tag-amber tag-plain">红冲</span>
            </td>
            <td>{{ row.direction === 'IN' ? '回款' : '付款' }}</td>
            <td>{{ label(CASH_TYPES, row.cashType) }}</td>
            <td>{{ row.projectName || '—' }}</td>
            <td>{{ row.counterpartyName || '—' }}</td>
            <td class="num"><MoneyText :value="row.amount" /></td>
            <td>
              <StatusTag :status="row.status" :label="label(CASH_STATUS, row.status)" />
            </td>
            <td class="cell-sub">
              {{ row.description || '—' }}
              <div v-if="row.voidReason" class="cell-sub">作废原因：{{ row.voidReason }}</div>
            </td>
            <td>
              <div class="row-actions">
                <button
                  v-if="canEditRow(row)"
                  class="btn btn-sm btn-ghost"
                  type="button"
                  @click="openEdit(row)"
                >
                  编辑
                </button>
                <button
                  v-if="canReverseRow(row)"
                  class="btn btn-sm btn-ghost"
                  type="button"
                  @click="openReverse(row)"
                >
                  红冲
                </button>
                <button
                  v-if="canVoid && row.status === 'ACTIVE'"
                  class="btn btn-sm btn-ghost"
                  type="button"
                  @click="openVoid(row)"
                >
                  作废
                </button>
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <div class="inline-note" style="margin-top: 14px">
      作废保留原记录并退出统计；红冲生成一条负数记录，净额参与统计。收付款可关联履约节点，但系统不做逐笔核销。
    </div>

    <Modal
      :open="showForm"
      :title="editing ? '编辑收付款' : `登记${directionLabel}`"
      wide
      @close="showForm = false"
    >
      <div class="form-grid">
        <div class="field">
          <label>项目</label>
          <select v-model.number="form.projectId" class="select">
            <option :value="0">
              {{ projects.length === 0 ? '不关联项目' : '请选择项目' }}
            </option>
            <option v-for="project in projects" :key="project.projectId" :value="project.projectId">
              {{ project.projectName }}（{{ project.projectCode }}）
            </option>
          </select>
          <div v-if="projects.length === 0" class="hint">
            该合同未关联项目，收付款可不选项目。
          </div>
          <div v-else-if="projects.length > 1" class="hint">
            多项目合同的收付款必须选择项目。
          </div>
        </div>
        <div class="field">
          <label>履约节点（可选）</label>
          <select v-model.number="form.milestoneId" class="select">
            <option :value="0">不关联节点</option>
            <option v-for="row in milestones" :key="row.id" :value="row.id">
              {{ fmtDate(row.plannedDate) }} · {{ label(MILESTONE_TYPES, row.milestoneType) }} ·
              {{ row.milestoneName }}
            </option>
          </select>
        </div>
        <div class="field">
          <label>资金类型</label>
          <select v-model="form.cashType" class="select">
            <option v-for="(name, code) in CASH_TYPES" :key="code" :value="code">{{ name }}</option>
          </select>
        </div>
        <div class="field">
          <label>金额</label>
          <input v-model="form.amount" class="input" type="number" min="0.01" step="0.01" />
        </div>
        <div class="field">
          <label>业务日期</label>
          <input v-model="form.transactionDate" class="input" type="date" />
        </div>
        <div class="field">
          <label>收付方式</label>
          <input v-model="form.paymentMethod" class="input" maxlength="32" />
        </div>
        <div class="field full">
          <label>说明</label>
          <textarea v-model="form.description" class="input" maxlength="2000" />
        </div>
      </div>
      <div v-if="isOutsource" class="inline-note" style="margin-top: 12px">
        当前累计已付 <MoneyText :value="summary.totalOut" />，合同有效金额
        <MoneyText :value="contract.currentAmount" />，剩余可付
        <MoneyText :value="remainingPayable" />。超出将被拒绝；如确需超付，请先走合同变更提高有效金额。
      </div>
      <template #footer>
        <button class="btn" type="button" @click="showForm = false">取消</button>
        <button class="btn btn-primary" type="button" :disabled="busy" @click="save">
          {{ busy ? '保存中…' : '保存' }}
        </button>
      </template>
    </Modal>

    <Modal :open="!!voidTarget" title="作废收付款" @close="voidTarget = null">
      <p class="page-sub" style="margin-bottom: 10px">
        {{ voidTarget?.cashCode }} · {{ fmtDate(voidTarget?.transactionDate) }} ·
        <MoneyText :value="voidTarget?.amount" />
      </p>
      <div class="field">
        <label>作废原因（必填）</label>
        <textarea v-model="voidReason" class="input" maxlength="500" />
      </div>
      <template #footer>
        <button class="btn" type="button" @click="voidTarget = null">取消</button>
        <button class="btn btn-danger" type="button" :disabled="voidBusy" @click="confirmVoid">
          {{ voidBusy ? '提交中…' : '确认作废' }}
        </button>
      </template>
    </Modal>

    <Modal :open="!!reverseTarget" title="红冲收付款" @close="reverseTarget = null">
      <p class="page-sub" style="margin-bottom: 10px">
        将生成一条负数记录，金额为 {{ reverseTarget ? Number(reverseTarget.amount).toFixed(2) : '' }}
        的相反数并指向原记录。
      </p>
      <div class="form-grid">
        <div class="field">
          <label>红冲日期</label>
          <input v-model="reverseDate" class="input" type="date" />
        </div>
        <div class="field full">
          <label>红冲原因（必填）</label>
          <textarea v-model="reverseReason" class="input" maxlength="500" />
        </div>
      </div>
      <template #footer>
        <button class="btn" type="button" @click="reverseTarget = null">取消</button>
        <button
          class="btn btn-primary"
          type="button"
          :disabled="reverseBusy"
          @click="confirmReverse"
        >
          {{ reverseBusy ? '提交中…' : '确认红冲' }}
        </button>
      </template>
    </Modal>
  </div>
</template>
