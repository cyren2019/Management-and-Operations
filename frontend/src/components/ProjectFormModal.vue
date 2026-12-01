<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { counterpartyApi, dictionaryApi, projectApi, userApi } from '../api'
import { ApiError } from '../api/http'
import type { Counterparty, DictItem, Project, UserLookup } from '../api/types'
import Modal from './Modal.vue'
import { auth, can } from '../stores/auth'
import { PROJECT_TYPES } from '../lib/labels'
import { toast } from '../stores/toast'

const props = defineProps<{
  open: boolean
  project: Project | null
}>()

const emit = defineEmits<{ close: []; saved: [project: Project] }>()

const users = ref<UserLookup[]>([])
const customers = ref<Counterparty[]>([])
const sources = ref<DictItem[]>([])
const saving = ref(false)
const error = ref('')

const form = reactive({
  projectName: '',
  projectType: 'SALES',
  managerId: auth.user?.id ?? 0,
  customerId: null as number | null,
  projectSource: '',
  plannedStartDate: '',
  plannedEndDate: '',
  projectGoal: '',
  description: '',
  version: 0,
})

async function loadOptions() {
  const jobs: Promise<unknown>[] = []
  jobs.push(userApi.lookup().then((rows) => (users.value = rows)))
  if (can('contract.view')) {
    jobs.push(
      counterpartyApi
        .list({ role: 'customer', status: 'ACTIVE', size: 200 })
        .then((page) => (customers.value = page.items)),
    )
  }
  jobs.push(
    dictionaryApi
      .list(['PROJECT_SOURCE'])
      .then((rows) => (sources.value = rows.filter((row) => row.type === 'PROJECT_SOURCE'))),
  )
  await Promise.allSettled(jobs)
}

function reset() {
  const project = props.project
  error.value = ''
  form.projectName = project?.projectName ?? ''
  form.projectType = project?.projectType ?? 'SALES'
  form.managerId = project?.managerId ?? auth.user?.id ?? 0
  form.customerId = project?.customerId ?? null
  form.projectSource = project?.projectSource ?? ''
  form.plannedStartDate = project?.plannedStartDate ?? ''
  form.plannedEndDate = project?.plannedEndDate ?? ''
  form.projectGoal = project?.projectGoal ?? ''
  form.description = project?.description ?? ''
  form.version = project?.version ?? 0
}

watch(
  () => [props.open, props.project],
  ([open]) => {
    if (open) {
      reset()
      void loadOptions()
    }
  },
  { immediate: true },
)

async function save() {
  error.value = ''
  if (!form.projectName.trim()) {
    error.value = '请填写项目名称'
    return
  }
  if (!form.managerId) {
    error.value = '请选择负责人'
    return
  }
  saving.value = true
  const body: Record<string, unknown> = {
    projectName: form.projectName.trim(),
    projectType: form.projectType,
    managerId: form.managerId,
    customerId: form.customerId,
    projectSource: form.projectSource || null,
    plannedStartDate: form.plannedStartDate || null,
    plannedEndDate: form.plannedEndDate || null,
    projectGoal: form.projectGoal || null,
    description: form.description || null,
  }
  try {
    let saved: Project
    if (props.project) {
      body.version = form.version
      saved = await projectApi.update(props.project.id, body)
      toast('项目已更新')
    } else {
      saved = await projectApi.create(body)
      toast('项目已创建为待立项')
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
  <Modal :open="open" :title="project ? '编辑项目' : '新建项目'" @close="emit('close')">
    <div class="form-grid">
      <div class="field full">
        <label>项目名称</label>
        <input v-model="form.projectName" class="input" maxlength="200" placeholder="如：2026 年某客户系统建设项目" />
      </div>

      <div class="field">
        <label>项目类型</label>
        <select v-model="form.projectType" class="select" :disabled="!!project && project.projectStatus !== 'PENDING'">
          <option v-for="(name, code) in PROJECT_TYPES" :key="code" :value="code">{{ name }}</option>
        </select>
        <span class="hint">立项后类型不可修改</span>
      </div>

      <div class="field">
        <label>负责人</label>
        <select v-model="form.managerId" class="select">
          <option v-for="user in users" :key="user.id" :value="user.id">
            {{ user.displayName }}（{{ user.username }}）
          </option>
        </select>
      </div>

      <div class="field">
        <label>客户</label>
        <select v-model="form.customerId" class="select">
          <option :value="null">未指定</option>
          <option v-for="item in customers" :key="item.id" :value="item.id">
            {{ item.name }}
          </option>
        </select>
      </div>

      <div class="field">
        <label>项目来源</label>
        <select v-model="form.projectSource" class="select">
          <option value="">未指定</option>
          <option v-for="item in sources" :key="item.code" :value="item.code">
            {{ item.name }}
          </option>
        </select>
      </div>

      <div class="field">
        <label>计划开始</label>
        <input v-model="form.plannedStartDate" class="input" type="date" />
      </div>

      <div class="field">
        <label>计划结束</label>
        <input v-model="form.plannedEndDate" class="input" type="date" />
      </div>

      <div class="field full">
        <label>项目目标</label>
        <textarea v-model="form.projectGoal" class="input" maxlength="2000" placeholder="可量化的交付目标、验收标准" />
      </div>

      <div class="field full">
        <label>项目描述</label>
        <textarea v-model="form.description" class="input" maxlength="2000" />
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
