<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { counterpartyApi, dictionaryApi, projectApi, userApi } from '../api'
import type {
  Counterparty,
  DictItem,
  Member,
  ProgressRecord,
  Project,
  ProjectContract,
  ProjectRelation,
  UserLookup,
} from '../api/types'
import AttachmentPanel from '../components/AttachmentPanel.vue'
import Modal from '../components/Modal.vue'
import MoneyText from '../components/MoneyText.vue'
import ProgressBar from '../components/ProgressBar.vue'
import ProjectFormModal from '../components/ProjectFormModal.vue'
import StatusTag from '../components/StatusTag.vue'
import { can } from '../stores/auth'
import { currentPeriod, fmtDate, fmtDateTime } from '../lib/format'
import {
  CONTRACT_DIRECTIONS,
  CONTRACT_RELATION_TYPES,
  CONTRACT_STATUS,
  CONTRACT_TYPES,
  MEMBER_ROLES,
  PROJECT_RELATION_TYPES,
  PROJECT_STATUS,
  PROJECT_TYPES,
  label,
} from '../lib/labels'
import { toast } from '../stores/toast'

const route = useRoute()
const router = useRouter()
const id = Number(route.params.id)

// The template renders only after loading succeeds; the cast keeps template
// type-checking from tripping over nullability on every field access.
const project = ref<Project>(undefined as unknown as Project)
const members = ref<Member[]>([])
const relations = ref<ProjectRelation[]>([])
const progress = ref<ProgressRecord[]>([])
const linkedContracts = ref<ProjectContract[]>([])
const users = ref<UserLookup[]>([])
const customers = ref<Counterparty[]>([])
const allProjects = ref<Project[]>([])
const sources = ref<DictItem[]>([])

const loading = ref(true)
const error = ref('')
const tab = ref(String(route.query.tab ?? 'basic'))

function openGraph() {
  if (!project.value) return
  void router.push({ path: '/relations', query: { projectId: String(project.value.id) } })
}

const showEdit = ref(false)
const showStatus = ref(false)
const statusTarget = ref('')
const statusReason = ref('')
const statusBusy = ref(false)

const memberForm = reactive({ userId: 0, memberRole: 'MEMBER' })
const memberBusy = ref(false)
const removingId = ref<number | null>(null)

const relationForm = reactive({ relatedProjectId: 0, relationType: 'RELATED', description: '' })
const relationBusy = ref(false)

const progressForm = reactive({
  period: currentPeriod(),
  progressPercent: 0,
  remark: '',
})
const progressBusy = ref(false)

const userMap = computed(() => new Map(users.value.map((user) => [user.id, user.displayName])))
const customerMap = computed(() => new Map(customers.value.map((row) => [row.id, row.name])))
const latestProgress = computed(() => progress.value[0] ?? null)
const sourceLabel = computed(() => {
  const code = project.value?.projectSource
  if (!code) return '—'
  return sources.value.find((item) => item.code === code)?.name ?? code
})

const tabs = computed(() => {
  const list = [
    { key: 'basic', text: '基本信息' },
    { key: 'members', text: '成员与关系' },
    { key: 'progress', text: '计划与进度' },
    { key: 'files', text: '文件' },
  ]
  if (can('contract.view')) {
    list.splice(3, 0, { key: 'contracts', text: '关联合同' })
  }
  return list
})

const transitions = computed(() => {
  const current = project.value?.projectStatus
  const map: Record<string, string[]> = {
    PENDING: ['ACTIVE', 'ARCHIVED'],
    ACTIVE: ['SUSPENDED', 'COMPLETED'],
    SUSPENDED: ['ACTIVE', 'COMPLETED'],
    COMPLETED: ['ARCHIVED'],
    ARCHIVED: ['COMPLETED'],
  }
  const list = map[current ?? ''] ?? []
  if (current === 'ARCHIVED') {
    return can('force.status_change') ? list : []
  }
  return list
})

function actionName(target: string): string {
  if (project.value?.projectStatus === 'ARCHIVED' && target === 'COMPLETED') return '取消归档'
  const names: Record<string, string> = {
    ACTIVE: project.value?.projectStatus === 'PENDING' ? '立项' : '恢复执行',
    SUSPENDED: '暂停项目',
    COMPLETED: '标记完成',
    ARCHIVED: '归档项目',
  }
  return names[target] ?? target
}

async function loadProject() {
  const row = await projectApi.get(id)
  project.value = row
  if (progress.value.length === 0) {
    progressForm.progressPercent = 0
  }
}

async function loadDetail() {
  const jobs: Promise<unknown>[] = [
    projectApi.members(id).then((rows) => (members.value = rows)),
    projectApi.relations(id).then((rows) => (relations.value = rows)),
    projectApi.progress(id).then((rows) => {
      progress.value = rows
      if (rows.length > 0 && progressForm.period === currentPeriod()) {
        progressForm.progressPercent = Number(rows[0].progressPercent)
      }
    }),
  ]
  if (can('contract.view')) {
    jobs.push(projectApi.contracts(id).then((rows) => (linkedContracts.value = rows)))
    jobs.push(
      counterpartyApi
        .list({ role: 'customer', size: 200 })
        .then((page) => (customers.value = page.items)),
    )
  }
  await Promise.allSettled(jobs)
}

async function loadAll() {
  loading.value = true
  error.value = ''
  try {
    await loadProject()
    await loadDetail()
  } catch (e) {
    error.value = e instanceof Error ? e.message : '项目加载失败'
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
  if (!project.value) return
  if (statusTarget.value === 'ARCHIVED' && !statusReason.value.trim()) {
    toast('归档必须填写原因', 'error')
    return
  }
  statusBusy.value = true
  try {
    project.value = await projectApi.changeStatus(
      id,
      statusTarget.value,
      statusReason.value.trim() || null,
      project.value.version,
    )
    toast(`项目状态已更新为${label(PROJECT_STATUS, project.value.projectStatus)}`)
    showStatus.value = false
  } catch (e) {
    toast(e instanceof Error ? e.message : '状态更新失败', 'error')
  } finally {
    statusBusy.value = false
  }
}

async function addMember() {
  if (!memberForm.userId) {
    toast('请选择成员', 'error')
    return
  }
  memberBusy.value = true
  try {
    await projectApi.addMember(id, memberForm.userId, memberForm.memberRole)
    toast('成员已添加')
    memberForm.userId = 0
    members.value = await projectApi.members(id)
  } catch (e) {
    toast(e instanceof Error ? e.message : '添加失败', 'error')
  } finally {
    memberBusy.value = false
  }
}

async function removeMember(userId: number) {
  try {
    await projectApi.removeMember(id, userId)
    toast('成员已移除')
    removingId.value = null
    members.value = await projectApi.members(id)
  } catch (e) {
    toast(e instanceof Error ? e.message : '移除失败', 'error')
  }
}

async function addRelation() {
  if (!relationForm.relatedProjectId) {
    toast('请选择关联项目', 'error')
    return
  }
  relationBusy.value = true
  try {
    await projectApi.addRelation(
      id,
      relationForm.relatedProjectId,
      relationForm.relationType,
      relationForm.description,
    )
    toast('项目关系已添加')
    relationForm.relatedProjectId = 0
    relationForm.description = ''
    relations.value = await projectApi.relations(id)
  } catch (e) {
    toast(e instanceof Error ? e.message : '添加失败', 'error')
  } finally {
    relationBusy.value = false
  }
}

async function saveProgress() {
  if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(progressForm.period)) {
    toast('期间格式为 YYYY-MM', 'error')
    return
  }
  const percent = Number(progressForm.progressPercent)
  if (!Number.isFinite(percent) || percent < 0 || percent > 100) {
    toast('进度需在 0 到 100 之间', 'error')
    return
  }
  progressBusy.value = true
  try {
    await projectApi.saveProgress(id, progressForm.period, percent, progressForm.remark)
    toast('进度已保存')
    progress.value = await projectApi.progress(id)
  } catch (e) {
    toast(e instanceof Error ? e.message : '进度保存失败', 'error')
  } finally {
    progressBusy.value = false
  }
}

onMounted(async () => {
  const jobs: Promise<unknown>[] = [
    userApi.lookup().then((rows) => (users.value = rows)),
    dictionaryApi
      .list(['PROJECT_SOURCE'])
      .then((rows) => (sources.value = rows.filter((row) => row.type === 'PROJECT_SOURCE'))),
  ]
  if (can('project.member')) {
    jobs.push(
      projectApi.list({ size: 200 }).then((page) => {
        allProjects.value = page.items.filter((item) => item.id !== id)
      }),
    )
  }
  await Promise.allSettled(jobs)
  await loadAll()
})

async function reloadAfterEdit() {
  try {
    await loadProject()
    await loadDetail()
    toast('项目已更新')
  } catch (e) {
    toast(e instanceof Error ? e.message : '刷新失败', 'error')
  }
}
</script>

<template>
  <div>
    <RouterLink to="/projects" class="back-link">← 返回项目列表</RouterLink>

    <div v-if="loading" class="loading-line">加载中…</div>
    <div v-else-if="error || !project" class="card">
      <div class="empty">
        <strong>无法打开项目</strong>
        {{ error || '项目不存在或不在当前数据范围内' }}
        <div style="margin-top: 10px">
          <button class="btn" type="button" @click="loadAll">重试</button>
        </div>
      </div>
    </div>

    <template v-else>
      <div class="detail-head">
        <div>
          <div class="detail-title">
            <h1>{{ project.projectName }}</h1>
            <StatusTag
              :status="project.projectStatus"
              :label="label(PROJECT_STATUS, project.projectStatus)"
            />
            <span class="tag tag-plain">{{ label(PROJECT_TYPES, project.projectType) }}</span>
          </div>
          <div class="page-sub mono">{{ project.projectCode }}</div>
        </div>
        <div class="actions">
          <button
            v-for="target in transitions"
            :key="target"
            class="btn"
            :class="{ 'btn-primary': target === 'ACTIVE' }"
            type="button"
            @click="openStatus(target)"
          >
            {{ actionName(target) }}
          </button>
          <button
            v-if="can('contract.view') && can('contract.graph')"
            class="btn"
            type="button"
            @click="openGraph"
          >
            查看关联图
          </button>
          <button
            v-if="can('project.update')"
            class="btn"
            type="button"
            @click="showEdit = true"
          >
            编辑项目
          </button>
        </div>
      </div>

      <div class="summary-strip">
        <div class="summary-cell">
          <div class="k">负责人</div>
          <div class="v small">{{ userMap.get(project.managerId) ?? `#${project.managerId}` }}</div>
        </div>
        <div class="summary-cell">
          <div class="k">客户</div>
          <div class="v small">
            {{
              project.customerId
                ? (customerMap.get(project.customerId) ?? `#${project.customerId}`)
                : '—'
            }}
          </div>
        </div>
        <div class="summary-cell">
          <div class="k">最新进度</div>
          <div class="v">{{ latestProgress ? `${Number(latestProgress.progressPercent)}%` : '—' }}</div>
        </div>
        <div class="summary-cell">
          <div class="k">计划周期</div>
          <div class="v small">
            {{ fmtDate(project.plannedStartDate) }} → {{ fmtDate(project.plannedEndDate) }}
          </div>
        </div>
        <div class="summary-cell">
          <div class="k">关联合同</div>
          <div class="v">{{ can('contract.view') ? linkedContracts.length : '—' }}</div>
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
              <div class="k">项目编号</div>
              <div class="v mono">{{ project.projectCode }}</div>
            </div>
            <div>
              <div class="k">项目类型</div>
              <div class="v">{{ label(PROJECT_TYPES, project.projectType) }}</div>
            </div>
            <div>
              <div class="k">项目来源</div>
              <div class="v">{{ sourceLabel }}</div>
            </div>
            <div>
              <div class="k">负责人</div>
              <div class="v">{{ userMap.get(project.managerId) ?? `#${project.managerId}` }}</div>
            </div>
            <div>
              <div class="k">计划开始</div>
              <div class="v">{{ fmtDate(project.plannedStartDate) }}</div>
            </div>
            <div>
              <div class="k">计划结束</div>
              <div class="v">{{ fmtDate(project.plannedEndDate) }}</div>
            </div>
            <div>
              <div class="k">实际开始</div>
              <div class="v">{{ fmtDate(project.actualStartDate) }}</div>
            </div>
            <div>
              <div class="k">实际结束</div>
              <div class="v">{{ fmtDate(project.actualEndDate) }}</div>
            </div>
            <div>
              <div class="k">创建时间</div>
              <div class="v">{{ fmtDateTime(project.createdAt) }}</div>
            </div>
            <div>
              <div class="k">更新时间</div>
              <div class="v">{{ fmtDateTime(project.updatedAt) }}</div>
            </div>
          </div>

          <div class="divider" />
          <div class="kv">
            <div style="grid-column: 1 / -1">
              <div class="k">项目目标</div>
              <div class="v" style="white-space: pre-wrap">{{ project.projectGoal || '—' }}</div>
            </div>
            <div style="grid-column: 1 / -1">
              <div class="k">项目描述</div>
              <div class="v" style="white-space: pre-wrap">{{ project.description || '—' }}</div>
            </div>
          </div>

          <div v-if="project.projectType === 'RD' || project.projectType === 'CAPITAL'" class="inline-note" style="margin-top: 16px">
            {{ project.projectType === 'RD' ? '研发' : '资本' }}项目扩展档案（
            {{ project.projectType === 'RD' ? '方向 / 目标 / 路线 / 成熟度' : '投资类别 / 计划 / 效益' }}）
            由研发与资产模块提供，M1 暂未开放。
          </div>
        </div>

        <div v-else-if="tab === 'members'" class="tab-body">
          <div style="display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap">
            <div>
              <div class="card-title">项目成员</div>
              <div class="card-hint">成员关系决定项目经理与相关角色的数据范围；负责人不需要重复添加。</div>
            </div>
          </div>

          <div v-if="members.length === 0" class="empty" style="padding: 26px">
            <strong>暂无成员</strong>
            添加成员后，其项目范围将包含本项目
          </div>
          <div v-else class="table-wrap" style="margin-top: 12px">
            <table class="data" style="min-width: 480px">
              <thead>
                <tr>
                  <th>成员</th>
                  <th>角色</th>
                  <th style="text-align: right">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="member in members" :key="member.userId">
                  <td>
                    <div class="cell-main">{{ member.displayName }}</div>
                    <div class="cell-sub mono">{{ member.username }}</div>
                  </td>
                  <td>{{ label(MEMBER_ROLES, member.memberRole) }}</td>
                  <td>
                    <div class="row-actions">
                      <template v-if="can('project.member')">
                        <template v-if="removingId === member.userId">
                          <button class="btn btn-sm btn-danger" type="button" @click="removeMember(member.userId)">
                            确认移除
                          </button>
                          <button class="btn btn-sm" type="button" @click="removingId = null">取消</button>
                        </template>
                        <button
                          v-else
                          class="btn btn-sm btn-ghost"
                          type="button"
                          @click="removingId = member.userId"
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

          <div v-if="can('project.member')" class="form-grid" style="margin-top: 16px; align-items: end">
            <div class="field">
              <label>添加成员</label>
              <select v-model="memberForm.userId" class="select">
                <option :value="0">选择人员</option>
                <option
                  v-for="user in users.filter((item) => item.id !== project.managerId && !members.some((m) => m.userId === item.id))"
                  :key="user.id"
                  :value="user.id"
                >
                  {{ user.displayName }}（{{ user.username }}）
                </option>
              </select>
            </div>
            <div class="field">
              <label>成员角色</label>
              <select v-model="memberForm.memberRole" class="select">
                <option v-for="(name, code) in MEMBER_ROLES" :key="code" :value="code">{{ name }}</option>
              </select>
            </div>
            <div class="field">
              <button class="btn" type="button" :disabled="memberBusy" @click="addMember">
                {{ memberBusy ? '添加中…' : '添加' }}
              </button>
            </div>
          </div>

          <div class="divider" />
          <div class="card-title">项目关系</div>
          <div class="card-hint">父子或相关项目会扩大相关角色的项目数据范围。</div>

          <div v-if="relations.length === 0" class="empty" style="padding: 22px">暂无项目关系</div>
          <div v-else class="table-wrap" style="margin-top: 10px">
            <table class="data" style="min-width: 520px">
              <thead>
                <tr>
                  <th>关联项目</th>
                  <th>关系</th>
                  <th>说明</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="relation in relations" :key="relation.id">
                  <td>
                    <RouterLink :to="`/projects/${relation.relatedProjectId}`" class="cell-main">
                      {{ relation.relatedProjectName }}
                    </RouterLink>
                    <div class="cell-sub mono">{{ relation.relatedProjectCode }}</div>
                  </td>
                  <td>{{ label(PROJECT_RELATION_TYPES, relation.relationType) }}</td>
                  <td class="cell-sub">{{ relation.description || '—' }}</td>
                </tr>
              </tbody>
            </table>
          </div>

          <div v-if="can('project.member')" class="form-grid" style="margin-top: 14px; align-items: end">
            <div class="field">
              <label>关联项目</label>
              <select v-model="relationForm.relatedProjectId" class="select">
                <option :value="0">选择项目</option>
                <option
                  v-for="item in allProjects.filter((p) => !relations.some((r) => r.relatedProjectId === p.id))"
                  :key="item.id"
                  :value="item.id"
                >
                  {{ item.projectName }}（{{ item.projectCode }}）
                </option>
              </select>
            </div>
            <div class="field">
              <label>关系类型</label>
              <select v-model="relationForm.relationType" class="select">
                <option v-for="(name, code) in PROJECT_RELATION_TYPES" :key="code" :value="code">{{ name }}</option>
              </select>
            </div>
            <div class="field">
              <label>说明</label>
              <input v-model="relationForm.description" class="input" />
            </div>
            <div class="field">
              <button class="btn" type="button" :disabled="relationBusy" @click="addRelation">
                {{ relationBusy ? '添加中…' : '添加关系' }}
              </button>
            </div>
          </div>
        </div>

        <div v-else-if="tab === 'progress'" class="tab-body">
          <div style="display: grid; grid-template-columns: minmax(0, 1.2fr) minmax(0, 1fr); gap: 22px">
            <div>
              <div class="card-title">进度历史</div>
              <div class="card-hint">按期间记录，最新一期用于驾驶舱与项目列表展示；归档后不可再更新。</div>

              <div v-if="progress.length === 0" class="empty" style="padding: 30px">
                <strong>暂无进度记录</strong>
                由项目经理按月更新
              </div>
              <div v-else class="table-wrap" style="margin-top: 12px">
                <table class="data" style="min-width: 420px">
                  <thead>
                    <tr>
                      <th>期间</th>
                      <th style="width: 45%">完成度</th>
                      <th>备注</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="row in progress" :key="row.id">
                      <td class="mono">{{ row.period }}</td>
                      <td>
                        <ProgressBar :value="row.progressPercent" />
                      </td>
                      <td class="cell-sub">{{ row.remark || '—' }}</td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>

            <div>
              <div class="card-title">更新进度</div>
              <template v-if="can('project.progress') && project.projectStatus !== 'ARCHIVED'">
                <div class="field" style="margin-top: 12px">
                  <label>期间</label>
                  <input v-model="progressForm.period" class="input" type="month" />
                </div>
                <div class="field" style="margin-top: 10px">
                  <label>完成度（%）</label>
                  <input
                    v-model.number="progressForm.progressPercent"
                    class="input"
                    type="number"
                    min="0"
                    max="100"
                    step="0.1"
                  />
                </div>
                <div class="field" style="margin-top: 10px">
                  <label>备注</label>
                  <textarea v-model="progressForm.remark" class="input" maxlength="500" />
                </div>
                <button class="btn btn-primary" type="button" style="margin-top: 12px" :disabled="progressBusy" @click="saveProgress">
                  {{ progressBusy ? '保存中…' : '保存本期进度' }}
                </button>
              </template>
              <div v-else class="inline-note" style="margin-top: 12px">
                {{ project.projectStatus === 'ARCHIVED' ? '项目已归档，进度只读。' : '当前账号没有更新项目进度的权限。' }}
              </div>
            </div>
          </div>
        </div>

        <div v-else-if="tab === 'contracts'" class="tab-body">
          <div class="card-title">关联合同</div>
          <div class="card-hint">合同通过项目关联关系形成分配金额；合计不得超过合同有效金额。</div>

          <div v-if="linkedContracts.length === 0" class="empty" style="padding: 30px">
            <strong>暂无关联合同</strong>
            在合同详情页把项目加入关联
          </div>
          <div v-else class="table-wrap" style="margin-top: 12px">
            <table class="data">
              <thead>
                <tr>
                  <th>合同</th>
                  <th>类型 / 方向</th>
                  <th>状态</th>
                  <th class="num">有效金额</th>
                  <th class="num">分配金额</th>
                  <th>关系</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in linkedContracts" :key="row.contractId">
                  <td>
                    <RouterLink :to="`/contracts/${row.contractId}`" class="cell-main">
                      {{ row.contractName }}
                    </RouterLink>
                    <div class="cell-sub mono">{{ row.contractCode }}</div>
                  </td>
                  <td>
                    {{ label(CONTRACT_TYPES, row.contractType) }} /
                    {{ label(CONTRACT_DIRECTIONS, row.contractDirection) }}
                  </td>
                  <td>
                    <StatusTag :status="row.contractStatus" :label="label(CONTRACT_STATUS, row.contractStatus)" />
                  </td>
                  <td class="num"><MoneyText :value="row.currentAmount" /></td>
                  <td class="num"><MoneyText :value="row.allocatedAmount" blank="—" /></td>
                  <td>{{ label(CONTRACT_RELATION_TYPES, row.relationType) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <div v-else-if="tab === 'files'" class="tab-body">
          <AttachmentPanel
            biz-type="PROJECT"
            :biz-id="project.id"
            :can-edit="can('project.update') && can('attachment.upload')"
          />
        </div>
      </section>

      <ProjectFormModal
        :open="showEdit"
        :project="project"
        @close="showEdit = false"
        @saved="reloadAfterEdit"
      />

      <Modal
        :open="showStatus"
        :title="`${actionName(statusTarget)} - ${project.projectName}`"
        @close="showStatus = false"
      >
        <p class="page-sub" style="margin-bottom: 12px">
          当前状态：{{ label(PROJECT_STATUS, project.projectStatus) }} →
          目标状态：{{ label(PROJECT_STATUS, statusTarget) }}
        </p>
        <div class="field">
          <label>{{ statusTarget === 'ARCHIVED' ? '归档原因（必填）' : '原因 / 备注（选填）' }}</label>
          <textarea v-model="statusReason" class="input" maxlength="500" />
        </div>
        <div v-if="statusTarget === 'ARCHIVED'" class="inline-note warn" style="margin-top: 12px">
          归档后不能新增成员、关系、进度、预算与成本；取消归档需要强制状态变更权限。
        </div>
        <template #footer>
          <button class="btn" type="button" @click="showStatus = false">取消</button>
          <button class="btn btn-primary" type="button" :disabled="statusBusy" @click="confirmStatus">
            {{ statusBusy ? '提交中…' : '确认' }}
          </button>
        </template>
      </Modal>
    </template>
  </div>
</template>
