<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { counterpartyApi, projectApi, userApi } from '../api'
import type { Counterparty, Project, UserLookup } from '../api/types'
import Pager from '../components/Pager.vue'
import ProjectFormModal from '../components/ProjectFormModal.vue'
import StatusTag from '../components/StatusTag.vue'
import { can } from '../stores/auth'
import { fmtDateTime } from '../lib/format'
import { PROJECT_STATUS, PROJECT_TYPES, label } from '../lib/labels'

const route = useRoute()
const router = useRouter()

const items = ref<Project[]>([])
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
const customers = ref<Counterparty[]>([])
const userMap = computed(() => new Map(users.value.map((user) => [user.id, user.displayName])))
const customerMap = computed(() => new Map(customers.value.map((row) => [row.id, row.name])))

const showForm = ref(false)
const editing = ref<Project | null>(null)

async function load() {
  loading.value = true
  error.value = ''
  try {
    const result = await projectApi.list({
      keyword: filters.keyword || undefined,
      type: filters.type || undefined,
      status: filters.status || undefined,
      page: page.value,
      size,
    })
    items.value = result.items
    total.value = result.total
  } catch (e) {
    error.value = e instanceof Error ? e.message : '项目列表加载失败'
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

function openEdit(project: Project) {
  editing.value = project
  showForm.value = true
}

function onSaved() {
  void load()
}

onMounted(async () => {
  void load()
  const jobs: Promise<unknown>[] = [
    userApi.lookup().then((rows) => (users.value = rows)),
  ]
  if (can('contract.view')) {
    jobs.push(
      counterpartyApi
        .list({ role: 'customer', size: 200 })
        .then((result) => (customers.value = result.items)),
    )
  }
  await Promise.allSettled(jobs)
})
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <h1>项目管理</h1>
        <p class="page-sub">项目是成本、收入与进度的业务载体；负责人与成员决定数据范围。</p>
      </div>
      <div class="actions">
        <button v-if="can('project.create')" class="btn btn-primary" type="button" @click="openCreate">
          新建项目
        </button>
      </div>
    </div>

    <section class="card">
      <form class="filters" @submit.prevent="applyFilters">
        <input
          v-model="filters.keyword"
          class="input grow"
          placeholder="项目编号或名称"
        />
        <select v-model="filters.type" class="select">
          <option value="">全部类型</option>
          <option v-for="(name, code) in PROJECT_TYPES" :key="code" :value="code">{{ name }}</option>
        </select>
        <select v-model="filters.status" class="select">
          <option value="">全部状态</option>
          <option v-for="(name, code) in PROJECT_STATUS" :key="code" :value="code">{{ name }}</option>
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
        <strong>没有匹配的项目</strong>
        调整筛选条件，或新建项目
      </div>
      <div v-else class="table-wrap">
        <table class="data">
          <thead>
            <tr>
              <th>项目</th>
              <th>类型</th>
              <th>负责人</th>
              <th>客户</th>
              <th>状态</th>
              <th>更新时间</th>
              <th style="text-align: right">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="project in items" :key="project.id">
              <td>
                <RouterLink :to="`/projects/${project.id}`" class="cell-main">
                  {{ project.projectName }}
                </RouterLink>
                <div class="cell-sub mono">{{ project.projectCode }}</div>
              </td>
              <td>{{ label(PROJECT_TYPES, project.projectType) }}</td>
              <td>{{ userMap.get(project.managerId) ?? `#${project.managerId}` }}</td>
              <td>
                {{ project.customerId ? (customerMap.get(project.customerId) ?? `#${project.customerId}`) : '—' }}
              </td>
              <td>
                <StatusTag
                  :status="project.projectStatus"
                  :label="label(PROJECT_STATUS, project.projectStatus)"
                />
              </td>
              <td class="cell-sub">{{ fmtDateTime(project.updatedAt) }}</td>
              <td>
                <div class="row-actions">
                  <RouterLink class="btn btn-sm" :to="`/projects/${project.id}`">详情</RouterLink>
                  <button
                    v-if="can('project.update')"
                    class="btn btn-sm btn-ghost"
                    type="button"
                    @click="openEdit(project)"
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

    <ProjectFormModal
      :open="showForm"
      :project="editing"
      @close="showForm = false"
      @saved="onSaved"
    />
  </div>
</template>
