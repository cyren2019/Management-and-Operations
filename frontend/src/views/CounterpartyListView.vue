<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { counterpartyApi } from '../api'
import { ApiError } from '../api/http'
import type { Counterparty } from '../api/types'
import Modal from '../components/Modal.vue'
import Pager from '../components/Pager.vue'
import StatusTag from '../components/StatusTag.vue'
import { can } from '../stores/auth'
import { USER_STATUS, label } from '../lib/labels'
import { toast } from '../stores/toast'

const items = ref<Counterparty[]>([])
const total = ref(0)
const page = ref(1)
const size = 20
const loading = ref(false)
const error = ref('')

const filters = reactive({ keyword: '', role: '', status: '' })

const showForm = ref(false)
const editing = ref<Counterparty | null>(null)
const saving = ref(false)
const formError = ref('')

const statusTarget = ref<Counterparty | null>(null)
const statusBusy = ref(false)

const form = reactive({
  name: '',
  shortName: '',
  customer: true,
  supplier: false,
  contactName: '',
  contactPhone: '',
  email: '',
  address: '',
  taxNo: '',
  remark: '',
})

async function load() {
  loading.value = true
  error.value = ''
  try {
    const result = await counterpartyApi.list({
      keyword: filters.keyword || undefined,
      role: filters.role || undefined,
      status: filters.status || undefined,
      page: page.value,
      size,
    })
    items.value = result.items
    total.value = result.total
  } catch (e) {
    error.value = e instanceof Error ? e.message : '往来单位加载失败'
  } finally {
    loading.value = false
  }
}

function applyFilters() {
  page.value = 1
  void load()
}

function goPage(next: number) {
  page.value = next
  void load()
}

function openCreate() {
  editing.value = null
  form.name = ''
  form.shortName = ''
  form.customer = true
  form.supplier = false
  form.contactName = ''
  form.contactPhone = ''
  form.email = ''
  form.address = ''
  form.taxNo = ''
  form.remark = ''
  formError.value = ''
  showForm.value = true
}

function openEdit(row: Counterparty) {
  editing.value = row
  form.name = row.name
  form.shortName = row.shortName ?? ''
  form.customer = row.customer
  form.supplier = row.supplier
  form.contactName = row.contactName ?? ''
  form.contactPhone = row.contactPhone ?? ''
  form.email = row.email ?? ''
  form.address = row.address ?? ''
  form.taxNo = row.taxNo ?? ''
  form.remark = row.remark ?? ''
  formError.value = ''
  showForm.value = true
}

async function save() {
  formError.value = ''
  if (!form.name.trim()) {
    formError.value = '名称必填'
    return
  }
  if (!form.customer && !form.supplier) {
    formError.value = '至少选择客户或供应商之一'
    return
  }
  saving.value = true
  const body = {
    name: form.name.trim(),
    shortName: form.shortName || null,
    customer: form.customer,
    supplier: form.supplier,
    contactName: form.contactName || null,
    contactPhone: form.contactPhone || null,
    email: form.email || null,
    address: form.address || null,
    taxNo: form.taxNo || null,
    remark: form.remark || null,
  }
  try {
    if (editing.value) {
      await counterpartyApi.update(editing.value.id, editing.value.version, body)
      toast('往来单位已更新')
    } else {
      await counterpartyApi.create(body)
      toast('往来单位已创建')
    }
    showForm.value = false
    await load()
  } catch (e) {
    if (e instanceof ApiError && e.fieldErrors.length > 0) {
      formError.value = e.fieldErrors.map((item) => item.message).join('；')
    } else {
      formError.value = e instanceof Error ? e.message : '保存失败'
    }
  } finally {
    saving.value = false
  }
}

async function toggleStatus() {
  if (!statusTarget.value) return
  const target = statusTarget.value
  statusBusy.value = true
  try {
    await counterpartyApi.changeStatus(
      target.id,
      target.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE',
      target.version,
    )
    toast(target.status === 'ACTIVE' ? '已停用' : '已启用')
    statusTarget.value = null
    await load()
  } catch (e) {
    toast(e instanceof Error ? e.message : '状态更新失败', 'error')
  } finally {
    statusBusy.value = false
  }
}

onMounted(load)
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <h1>往来单位</h1>
        <p class="page-sub">客户与供应商统一主数据；收入合同挂客户，支出合同挂供应商。</p>
      </div>
      <div class="actions">
        <button v-if="can('contract.create')" class="btn btn-primary" type="button" @click="openCreate">
          新建往来单位
        </button>
      </div>
    </div>

    <section class="card">
      <form class="filters" @submit.prevent="applyFilters">
        <input v-model="filters.keyword" class="input grow" placeholder="编码或名称" />
        <select v-model="filters.role" class="select">
          <option value="">全部角色</option>
          <option value="customer">客户</option>
          <option value="supplier">供应商</option>
        </select>
        <select v-model="filters.status" class="select">
          <option value="">全部状态</option>
          <option v-for="(name, code) in USER_STATUS" :key="code" :value="code">{{ name }}</option>
        </select>
        <button class="btn btn-primary" type="submit">查询</button>
        <button
          class="btn"
          type="button"
          @click="filters.keyword = ''; filters.role = ''; filters.status = ''; applyFilters()"
        >
          重置
        </button>
      </form>

      <div v-if="loading" class="loading-line">加载中…</div>
      <div v-else-if="error" class="empty">
        <strong>加载失败</strong>
        {{ error }}
        <div style="margin-top: 10px"><button class="btn" type="button" @click="load">重试</button></div>
      </div>
      <div v-else-if="items.length === 0" class="empty">
        <strong>暂无往来单位</strong>
        新建客户或供应商后可创建合同
      </div>
      <div v-else class="table-wrap">
        <table class="data">
          <thead>
            <tr>
              <th>编码</th>
              <th>名称</th>
              <th>角色</th>
              <th>联系人</th>
              <th>联系电话</th>
              <th>状态</th>
              <th style="text-align: right">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in items" :key="row.id">
              <td class="mono">{{ row.code }}</td>
              <td>
                <div class="cell-main">{{ row.name }}</div>
                <div v-if="row.shortName" class="cell-sub">{{ row.shortName }}</div>
              </td>
              <td>
                <span v-if="row.customer" class="tag tag-blue tag-plain">客户</span>
                <span v-if="row.supplier" class="tag tag-green tag-plain" style="margin-left: 4px">供应商</span>
              </td>
              <td>{{ row.contactName || '—' }}</td>
              <td>{{ row.contactPhone || '—' }}</td>
              <td>
                <StatusTag :status="row.status" :label="label(USER_STATUS, row.status)" />
              </td>
              <td>
                <div class="row-actions">
                  <button
                    v-if="can('contract.update')"
                    class="btn btn-sm btn-ghost"
                    type="button"
                    @click="openEdit(row)"
                  >
                    编辑
                  </button>
                  <button
                    v-if="can('contract.update')"
                    class="btn btn-sm btn-ghost"
                    type="button"
                    @click="statusTarget = row"
                  >
                    {{ row.status === 'ACTIVE' ? '停用' : '启用' }}
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <Pager v-if="!loading && !error && items.length > 0" :total="total" :page="page" :size="size" @update:page="goPage" />
    </section>

    <Modal :open="showForm" :title="editing ? '编辑往来单位' : '新建往来单位'" wide @close="showForm = false">
      <div class="form-grid">
        <div class="field">
          <label>编码</label>
          <div v-if="editing" class="input mono code-readonly">{{ editing.code }}</div>
          <div v-else class="input code-readonly">保存后自动生成（WL + 年份 + 流水号）</div>
        </div>
        <div class="field">
          <label>名称</label>
          <input v-model="form.name" class="input" maxlength="200" />
        </div>
        <div class="field">
          <label>简称</label>
          <input v-model="form.shortName" class="input" maxlength="100" />
        </div>
        <div class="field">
          <label>角色</label>
          <div style="display: flex; gap: 16px; align-items: center; height: 36px">
            <label class="check"><input v-model="form.customer" type="checkbox" /> 客户</label>
            <label class="check"><input v-model="form.supplier" type="checkbox" /> 供应商</label>
          </div>
        </div>
        <div class="field">
          <label>联系人</label>
          <input v-model="form.contactName" class="input" maxlength="100" />
        </div>
        <div class="field">
          <label>联系电话</label>
          <input v-model="form.contactPhone" class="input" maxlength="32" />
        </div>
        <div class="field">
          <label>邮箱</label>
          <input v-model="form.email" class="input" type="email" maxlength="128" />
        </div>
        <div class="field">
          <label>税号</label>
          <input v-model="form.taxNo" class="input" maxlength="64" />
        </div>
        <div class="field full">
          <label>地址</label>
          <input v-model="form.address" class="input" maxlength="300" />
        </div>
        <div class="field full">
          <label>备注</label>
          <textarea v-model="form.remark" class="input" maxlength="2000" />
        </div>
      </div>
      <div v-if="formError" class="form-error" style="margin-top: 14px">{{ formError }}</div>
      <template #footer>
        <button class="btn" type="button" @click="showForm = false">取消</button>
        <button class="btn btn-primary" type="button" :disabled="saving" @click="save">
          {{ saving ? '保存中…' : '保存' }}
        </button>
      </template>
    </Modal>

    <Modal
      :open="!!statusTarget"
      :title="statusTarget?.status === 'ACTIVE' ? '停用往来单位' : '启用往来单位'"
      @close="statusTarget = null"
    >
      <p class="page-sub">
        确定要{{ statusTarget?.status === 'ACTIVE' ? '停用' : '启用' }}
        <strong>{{ statusTarget?.name }}</strong> 吗？
      </p>
      <div v-if="statusTarget?.status === 'ACTIVE'" class="inline-note warn" style="margin-top: 12px">
        停用后不能在新合同中选择该单位；已有合同不受影响。
      </div>
      <template #footer>
        <button class="btn" type="button" @click="statusTarget = null">取消</button>
        <button class="btn btn-primary" type="button" :disabled="statusBusy" @click="toggleStatus">
          {{ statusBusy ? '提交中…' : '确认' }}
        </button>
      </template>
    </Modal>
  </div>
</template>

<style scoped>
.code-readonly {
  display: flex;
  align-items: center;
  color: var(--muted);
  background: var(--canvas);
  cursor: default;
}
</style>
