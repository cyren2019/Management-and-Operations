<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { milestoneApi } from '../api'
import type { Milestone } from '../api/types'
import Modal from './Modal.vue'
import MoneyText from './MoneyText.vue'
import StatusTag from './StatusTag.vue'
import { toast } from '../stores/toast'
import { fmtDate } from '../lib/format'
import {
  MILESTONE_TYPES,
  MILESTONE_TYPES_BY_CONTRACT,
  label,
} from '../lib/labels'

const props = defineProps<{
  contractId: number
  contractType: string
  canEdit: boolean
}>()

const rows = ref<Milestone[]>([])
const loading = ref(true)
const error = ref('')

const showForm = ref(false)
const editing = ref<Milestone | null>(null)
const busy = ref(false)
const form = reactive({
  milestoneType: 'COLLECTION',
  milestoneName: '',
  plannedDate: '',
  plannedAmount: '' as number | string,
  completed: false,
  completedDate: '',
  acceptanceResult: '',
  remark: '',
})

const showGenerate = ref(false)
const generateBusy = ref(false)
const generateForm = reactive({
  milestoneType: 'COLLECTION',
  fromMonth: '',
  toMonth: '',
  totalAmount: '' as number | string,
})

const removing = ref<number | null>(null)

const typeOptions = computed<Record<string, string>>(
  () => MILESTONE_TYPES_BY_CONTRACT[props.contractType] ?? MILESTONE_TYPES,
)

const generateTypes = computed<Record<string, string>>(() => {
  if (props.contractType === 'SALES') {
    return { COLLECTION: '收款节点' } as Record<string, string>
  }
  if (props.contractType === 'OUTSOURCE' || props.contractType === 'PURCHASE') {
    return { PAYMENT: '付款节点' } as Record<string, string>
  }
  return { COLLECTION: '收款节点', PAYMENT: '付款节点' } as Record<string, string>
})


function ymOffset(offset: number) {
  const date = new Date()
  date.setDate(1)
  date.setMonth(date.getMonth() + offset)
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    rows.value = await milestoneApi.list(props.contractId)
  } catch (e) {
    error.value = e instanceof Error ? e.message : '履约节点加载失败'
  } finally {
    loading.value = false
  }
}

function defaultType() {
  const keys = Object.keys(typeOptions.value)
  return keys[0] ?? 'COLLECTION'
}

function openCreate() {
  editing.value = null
  form.milestoneType = defaultType()
  form.milestoneName = ''
  form.plannedDate = ''
  form.plannedAmount = ''
  form.completed = false
  form.completedDate = ''
  form.acceptanceResult = ''
  form.remark = ''
  showForm.value = true
}

function openEdit(row: Milestone) {
  editing.value = row
  form.milestoneType = row.milestoneType
  form.milestoneName = row.milestoneName
  form.plannedDate = row.plannedDate ?? ''
  form.plannedAmount = row.plannedAmount
  form.completed = row.completed
  form.completedDate = row.completedDate ?? ''
  form.acceptanceResult = row.acceptanceResult ?? ''
  form.remark = row.remark ?? ''
  showForm.value = true
}

async function save() {
  if (!form.milestoneName.trim()) {
    toast('请填写节点名称', 'error')
    return
  }
  if (!form.plannedDate) {
    toast('请选择计划日期', 'error')
    return
  }
  const amount = Number(form.plannedAmount)
  if (!Number.isFinite(amount) || amount < 0) {
    toast('请填写有效的计划金额', 'error')
    return
  }
  busy.value = true
  const body = {
    milestoneType: form.milestoneType,
    milestoneName: form.milestoneName.trim(),
    plannedDate: form.plannedDate,
    plannedAmount: amount,
    completed: form.completed,
    completedDate: form.completedDate || null,
    acceptanceResult: form.acceptanceResult || null,
    remark: form.remark || null,
  }
  try {
    if (editing.value) {
      await milestoneApi.update(props.contractId, editing.value.id, body)
      toast('履约节点已更新')
    } else {
      await milestoneApi.create(props.contractId, body)
      toast('履约节点已新增')
    }
    showForm.value = false
    await load()
  } catch (e) {
    toast(e instanceof Error ? e.message : '保存失败', 'error')
  } finally {
    busy.value = false
  }
}

async function remove(row: Milestone) {
  try {
    await milestoneApi.remove(props.contractId, row.id)
    toast('履约节点已删除')
    removing.value = null
    await load()
  } catch (e) {
    toast(e instanceof Error ? e.message : '删除失败', 'error')
  }
}

function openGenerate() {
  generateForm.milestoneType = defaultType()
  generateForm.fromMonth = ymOffset(0)
  generateForm.toMonth = ymOffset(5)
  generateForm.totalAmount = ''
  showGenerate.value = true
}

async function generate() {
  const total = Number(generateForm.totalAmount)
  if (!Number.isFinite(total) || total <= 0) {
    toast('请填写计划总额', 'error')
    return
  }
  if (!generateForm.fromMonth || !generateForm.toMonth) {
    toast('请选择起始与结束月份', 'error')
    return
  }
  generateBusy.value = true
  try {
    await milestoneApi.generate(props.contractId, {
      milestoneType: generateForm.milestoneType,
      fromMonth: `${generateForm.fromMonth}-01`,
      toMonth: `${generateForm.toMonth}-01`,
      totalAmount: total,
    })
    toast('月度节点已生成')
    showGenerate.value = false
    await load()
  } catch (e) {
    toast(e instanceof Error ? e.message : '生成失败', 'error')
  } finally {
    generateBusy.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="tab-body">
    <div style="display: flex; justify-content: space-between; gap: 12px; flex-wrap: wrap">
      <div>
        <div class="card-title">履约节点</div>
        <div class="card-hint">
          计划层的唯一来源。承揽合同录收款节点，外委/采购合同录付款节点；执行视图按月取数。
        </div>
      </div>
      <div v-if="canEdit" class="actions" style="display: flex; gap: 8px">
        <button class="btn" type="button" @click="openGenerate">按月生成</button>
        <button class="btn btn-primary" type="button" @click="openCreate">新增节点</button>
      </div>
    </div>

    <div v-if="loading" class="loading-line">加载中…</div>
    <div v-else-if="error" class="empty">
      <strong>履约节点加载失败</strong>
      {{ error }}
      <div style="margin-top: 10px">
        <button class="btn" type="button" @click="load">重试</button>
      </div>
    </div>
    <div v-else-if="rows.length === 0" class="empty" style="padding: 30px">
      <strong>暂无履约节点</strong>
      录入收款/付款节点后，合同执行视图才有计划数据
    </div>
    <div v-else class="table-wrap" style="margin-top: 14px">
      <table class="data" style="min-width: 820px">
        <thead>
          <tr>
            <th>#</th>
            <th>类型</th>
            <th>节点</th>
            <th>计划日期</th>
            <th class="num">计划金额</th>
            <th>完成</th>
            <th>验收/备注</th>
            <th v-if="canEdit" style="text-align: right">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in rows" :key="row.id">
            <td class="mono">{{ row.seqNo }}</td>
            <td>{{ label(MILESTONE_TYPES, row.milestoneType) }}</td>
            <td class="cell-main">{{ row.milestoneName }}</td>
            <td class="cell-sub">{{ fmtDate(row.plannedDate) }}</td>
            <td class="num"><MoneyText :value="row.plannedAmount" /></td>
            <td>
              <StatusTag
                :status="row.completed ? 'COMPLETED' : 'PENDING'"
                :label="row.completed ? '已完成' : '未完成'"
              />
            </td>
            <td class="cell-sub">
              {{ row.acceptanceResult || row.remark || '—' }}
              <span v-if="row.completedDate" class="cell-sub">（{{ fmtDate(row.completedDate) }}）</span>
            </td>
            <td v-if="canEdit">
              <div class="row-actions">
                <button class="btn btn-sm btn-ghost" type="button" @click="openEdit(row)">
                  编辑
                </button>
                <template v-if="!row.completed">
                  <template v-if="removing === row.id">
                    <button class="btn btn-sm btn-danger" type="button" @click="remove(row)">
                      确认删除
                    </button>
                    <button class="btn btn-sm" type="button" @click="removing = null">
                      取消
                    </button>
                  </template>
                  <button
                    v-else
                    class="btn btn-sm btn-ghost"
                    type="button"
                    @click="removing = row.id"
                  >
                    删除
                  </button>
                </template>
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <Modal
      :open="showForm"
      :title="editing ? '编辑履约节点' : '新增履约节点'"
      wide
      @close="showForm = false"
    >
      <div class="form-grid">
        <div class="field">
          <label>节点类型</label>
          <select v-model="form.milestoneType" class="select">
            <option v-for="(name, code) in typeOptions" :key="code" :value="code">
              {{ name }}
            </option>
          </select>
        </div>
        <div class="field">
          <label>节点名称</label>
          <input v-model="form.milestoneName" class="input" maxlength="200" />
        </div>
        <div class="field">
          <label>计划日期</label>
          <input v-model="form.plannedDate" class="input" type="date" />
        </div>
        <div class="field">
          <label>计划金额</label>
          <input
            v-model="form.plannedAmount"
            class="input"
            type="number"
            min="0"
            step="0.01"
          />
        </div>
        <div class="field">
          <label>是否完成</label>
          <label style="display: flex; align-items: center; gap: 8px; padding-top: 8px">
            <input v-model="form.completed" type="checkbox" />
            已完成
          </label>
        </div>
        <div class="field">
          <label>完成日期</label>
          <input v-model="form.completedDate" class="input" type="date" :disabled="!form.completed" />
        </div>
        <div class="field">
          <label>验收结果</label>
          <input v-model="form.acceptanceResult" class="input" maxlength="200" />
        </div>
        <div class="field full">
          <label>备注</label>
          <textarea v-model="form.remark" class="input" maxlength="500" />
        </div>
      </div>
      <div v-if="editing?.completed" class="inline-note warn" style="margin-top: 12px">
        已完成节点只能修改验收结果与备注；计划类型、日期、金额不可变更，也不可删除。
      </div>
      <template #footer>
        <button class="btn" type="button" @click="showForm = false">取消</button>
        <button class="btn btn-primary" type="button" :disabled="busy" @click="save">
          {{ busy ? '保存中…' : '保存' }}
        </button>
      </template>
    </Modal>

    <Modal :open="showGenerate" title="按合同期间按月生成节点" @close="showGenerate = false">
      <div class="form-grid">
        <div class="field">
          <label>节点类型</label>
          <select v-model="generateForm.milestoneType" class="select">
            <option v-for="(name, code) in generateTypes" :key="code" :value="code">
              {{ name }}
            </option>
          </select>
        </div>
        <div class="field">
          <label>起始月份</label>
          <input v-model="generateForm.fromMonth" class="input" type="month" />
        </div>
        <div class="field">
          <label>结束月份</label>
          <input v-model="generateForm.toMonth" class="input" type="month" />
        </div>
        <div class="field">
          <label>计划总额</label>
          <input
            v-model="generateForm.totalAmount"
            class="input"
            type="number"
            min="0.01"
            step="0.01"
          />
        </div>
      </div>
      <div class="inline-note" style="margin-top: 12px">
        金额按月等分，末月吸收尾差；生成后为普通履约节点，可逐条修改。同类型同期已有节点时不会重复生成。
      </div>
      <template #footer>
        <button class="btn" type="button" @click="showGenerate = false">取消</button>
        <button class="btn btn-primary" type="button" :disabled="generateBusy" @click="generate">
          {{ generateBusy ? '生成中…' : '生成' }}
        </button>
      </template>
    </Modal>
  </div>
</template>
