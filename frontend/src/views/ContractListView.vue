<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { contractApi, counterpartyApi, userApi } from '../api'
import type { Contract, Counterparty, UserLookup } from '../api/types'
import ContractFormModal from '../components/ContractFormModal.vue'
import MoneyText from '../components/MoneyText.vue'
import Pager from '../components/Pager.vue'
import StatusTag from '../components/StatusTag.vue'
import { can } from '../stores/auth'
import { fmtDate } from '../lib/format'
import {
  CONTRACT_DIRECTIONS,
  CONTRACT_STATUS,
  CONTRACT_TYPES,
  label,
} from '../lib/labels'

const route = useRoute()
const router = useRouter()

const items = ref<Contract[]>([])
const total = ref(0)
const page = ref(Number(route.query.page ?? 1) || 1)
const size = 20
const loading = ref(false)
const error = ref('')

const filters = reactive({
  keyword: String(route.query.keyword ?? ''),
  type: String(route.query.type ?? ''),
  status: String(route.query.status ?? ''),
})

const users = ref<UserLookup[]>([])
const counterparties = ref<Counterparty[]>([])
const userMap = computed(() => new Map(users.value.map((user) => [user.id, user.displayName])))
const partyMap = computed(() => new Map(counterparties.value.map((row) => [row.id, row.name])))

const showForm = ref(false)
const editing = ref<Contract | null>(null)

async function load() {
  loading.value = true
  error.value = ''
  try {
    const result = await contractApi.list({
      keyword: filters.keyword || undefined,
      type: filters.type || undefined,
      status: filters.status || undefined,
      page: page.value,
      size,
    })
    items.value = result.items
    total.value = result.total
  } catch (e) {
    error.value = e instanceof Error ? e.message : '合同列表加载失败'
  } finally {
    loading.value = false
  }
}

function syncUrl() {
  void router.replace({
    query: {
      keyword: filters.keyword || undefined,
      type: filters.type || undefined,
      status: filters.status || undefined,
      page: page.value > 1 ? String(page.value) : undefined,
    },
  })
}

function applyFilters() {
  page.value = 1
  syncUrl()
  void load()
}

function resetFilters() {
  filters.keyword = ''
  filters.type = ''
  filters.status = ''
  applyFilters()
}

function goPage(next: number) {
  page.value = next
  syncUrl()
  void load()
}

function openCreate() {
  editing.value = null
  showForm.value = true
}

function openEdit(contract: Contract) {
  editing.value = contract
  showForm.value = true
}

onMounted(async () => {
  void load()
  const jobs: Promise<unknown>[] = [
    userApi.lookup().then((rows) => (users.value = rows)),
  ]
  jobs.push(
    counterpartyApi
      .list({ size: 200 })
      .then((result) => (counterparties.value = result.items)),
  )
  await Promise.allSettled(jobs)
})
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <h1>合同管理</h1>
        <p class="page-sub">合同是交易主线：有效金额 = 原始金额 + 已审核变更；生效前必须关联项目。</p>
      </div>
      <div class="actions">
        <button v-if="can('contract.create')" class="btn btn-primary" type="button" @click="openCreate">
          新建合同
        </button>
      </div>
    </div>

    <section class="card">
      <form class="filters" @submit.prevent="applyFilters">
        <input v-model="filters.keyword" class="input grow" placeholder="合同编号或名称" />
        <select v-model="filters.type" class="select">
          <option value="">全部类型</option>
          <option v-for="(name, code) in CONTRACT_TYPES" :key="code" :value="code">{{ name }}</option>
        </select>
        <select v-model="filters.status" class="select">
          <option value="">全部状态</option>
          <option v-for="(name, code) in CONTRACT_STATUS" :key="code" :value="code">{{ name }}</option>
        </select>
        <button class="btn btn-primary" type="submit">查询</button>
        <button class="btn" type="button" @click="resetFilters">重置</button>
      </form>

      <div v-if="loading" class="loading-line">加载中…</div>
      <div v-else-if="error" class="empty">
        <strong>加载失败</strong>
        {{ error }}
        <div style="margin-top: 10px">
          <button class="btn" type="button" @click="load">重试</button>
        </div>
      </div>
      <div v-else-if="items.length === 0" class="empty">
        <strong>没有匹配的合同</strong>
        调整筛选条件，或新建合同
      </div>
      <div v-else class="table-wrap">
        <table class="data" style="min-width: 920px">
          <thead>
            <tr>
              <th>合同</th>
              <th>类型 / 方向</th>
              <th>客户 / 供应商</th>
              <th class="num">有效金额</th>
              <th>负责人</th>
              <th>签订日期</th>
              <th>状态</th>
              <th style="text-align: right">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="contract in items" :key="contract.id">
              <td>
                <RouterLink :to="`/contracts/${contract.id}`" class="cell-main">
                  {{ contract.contractName }}
                </RouterLink>
                <div class="cell-sub mono">{{ contract.contractCode }}</div>
                <div v-if="contract.unlinkedOutsource" class="cell-sub">
                  <span class="tag tag-amber tag-plain">未关联承揽</span>
                </div>
              </td>
              <td>
                {{ label(CONTRACT_TYPES, contract.contractType) }} /
                {{ label(CONTRACT_DIRECTIONS, contract.contractDirection) }}
              </td>
              <td>
                {{
                  contract.customerId
                    ? (partyMap.get(contract.customerId) ?? `#${contract.customerId}`)
                    : contract.supplierId
                      ? (partyMap.get(contract.supplierId) ?? `#${contract.supplierId}`)
                      : '—'
                }}
              </td>
              <td class="num"><MoneyText :value="contract.currentAmount" /></td>
              <td>{{ userMap.get(contract.ownerId) ?? `#${contract.ownerId}` }}</td>
              <td class="cell-sub">{{ fmtDate(contract.signDate) }}</td>
              <td>
                <StatusTag
                  :status="contract.contractStatus"
                  :label="label(CONTRACT_STATUS, contract.contractStatus)"
                />
              </td>
              <td>
                <div class="row-actions">
                  <RouterLink class="btn btn-sm" :to="`/contracts/${contract.id}`">详情</RouterLink>
                  <button
                    v-if="can('contract.update')"
                    class="btn btn-sm btn-ghost"
                    type="button"
                    @click="openEdit(contract)"
                  >
                    编辑
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <Pager v-if="!loading && !error && items.length > 0" :total="total" :page="page" :size="size" @update:page="goPage" />
    </section>

    <ContractFormModal
      :open="showForm"
      :contract="editing"
      @close="showForm = false"
      @saved="load"
    />
  </div>
</template>
