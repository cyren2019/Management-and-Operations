<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { roleApi, userApi } from '../api'
import { ApiError } from '../api/http'
import type { Role, SessionView, User } from '../api/types'
import Modal from '../components/Modal.vue'
import Pager from '../components/Pager.vue'
import StatusTag from '../components/StatusTag.vue'
import { auth, can } from '../stores/auth'
import { ROLE_NAMES, USER_STATUS, label } from '../lib/labels'
import { fmtDateTime } from '../lib/format'
import { toast } from '../stores/toast'

const items = ref<User[]>([])
const total = ref(0)
const page = ref(1)
const size = 20
const loading = ref(false)
const error = ref('')
const roles = ref<Role[]>([])

const filters = reactive({ keyword: '', status: '' })

const showForm = ref(false)
const editing = ref<User | null>(null)
const saving = ref(false)
const formError = ref('')
const form = reactive({
  username: '',
  password: '',
  displayName: '',
  phone: '',
  email: '',
  status: 'ACTIVE',
  roleCodes: [] as string[],
  mustChangePassword: true,
})

const resetTarget = ref<User | null>(null)
const resetResult = ref<{ temporaryPassword: string | null } | null>(null)
const resetBusy = ref(false)

const sessionsTarget = ref<User | null>(null)
const sessions = ref<SessionView[]>([])
const sessionsLoading = ref(false)

const logoutTarget = ref<User | null>(null)
const logoutBusy = ref(false)

const isSelf = computed(() => editing.value?.id === auth.user?.id)

async function load() {
  loading.value = true
  error.value = ''
  try {
    const result = await userApi.list({
      keyword: filters.keyword || undefined,
      status: filters.status || undefined,
      page: page.value,
      size,
    })
    items.value = result.items
    total.value = result.total
  } catch (e) {
    error.value = e instanceof Error ? e.message : '用户列表加载失败'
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
  form.username = ''
  form.password = ''
  form.displayName = ''
  form.phone = ''
  form.email = ''
  form.status = 'ACTIVE'
  form.roleCodes = []
  form.mustChangePassword = true
  formError.value = ''
  showForm.value = true
}

function openEdit(user: User) {
  editing.value = user
  form.username = user.username
  form.password = ''
  form.displayName = user.displayName
  form.phone = user.phone ?? ''
  form.email = user.email ?? ''
  form.status = user.status
  form.roleCodes = [...user.roles]
  form.mustChangePassword = user.mustChangePassword
  formError.value = ''
  showForm.value = true
}

function toggleRole(code: string) {
  const index = form.roleCodes.indexOf(code)
  if (index >= 0) form.roleCodes.splice(index, 1)
  else form.roleCodes.push(code)
}

async function save() {
  formError.value = ''
  if (!form.displayName.trim()) {
    formError.value = '请填写姓名'
    return
  }
  if (!editing.value && form.password.length < 10) {
    formError.value = '初始密码至少 10 位'
    return
  }
  if (form.roleCodes.length === 0) {
    formError.value = '至少选择一个角色'
    return
  }
  saving.value = true
  try {
    if (editing.value) {
      await userApi.update(editing.value.id, {
        displayName: form.displayName.trim(),
        phone: form.phone || null,
        email: form.email || null,
        status: form.status,
        roleCodes: form.roleCodes,
      })
      toast('用户已更新')
    } else {
      await userApi.create({
        username: form.username.trim(),
        password: form.password,
        displayName: form.displayName.trim(),
        phone: form.phone || null,
        email: form.email || null,
        roleCodes: form.roleCodes,
        mustChangePassword: form.mustChangePassword,
      })
      toast('用户已创建，首次登录需修改密码')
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

async function resetPassword() {
  if (!resetTarget.value) return
  resetBusy.value = true
  try {
    const result = await userApi.resetPassword(resetTarget.value.id)
    resetResult.value = { temporaryPassword: result.temporaryPassword }
    toast('密码已重置，目标用户会话已失效')
    await load()
  } catch (e) {
    toast(e instanceof Error ? e.message : '重置失败', 'error')
  } finally {
    resetBusy.value = false
  }
}

async function openSessions(user: User) {
  sessionsTarget.value = user
  sessions.value = []
  sessionsLoading.value = true
  try {
    sessions.value = await userApi.sessions(user.id)
  } catch (e) {
    toast(e instanceof Error ? e.message : '会话加载失败', 'error')
  } finally {
    sessionsLoading.value = false
  }
}

async function confirmLogout() {
  if (!logoutTarget.value) return
  logoutBusy.value = true
  try {
    const result = await userApi.forceLogout(logoutTarget.value.id)
    toast(`已下线 ${result.expiredSessions} 个会话`)
    logoutTarget.value = null
    await load()
  } catch (e) {
    toast(e instanceof Error ? e.message : '操作失败', 'error')
  } finally {
    logoutBusy.value = false
  }
}

async function copyPassword() {
  const value = resetResult.value?.temporaryPassword
  if (!value) return
  try {
    await navigator.clipboard.writeText(value)
    toast('临时密码已复制')
  } catch {
    toast('复制失败，请手动选择文本', 'error')
  }
}

onMounted(async () => {
  void load()
  try {
    roles.value = await roleApi.list()
  } catch {
    roles.value = []
  }
})
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <h1>用户与角色</h1>
        <p class="page-sub">账号停用、重置密码与强制下线会立即吊销该用户全部会话。</p>
      </div>
      <div class="actions">
        <button v-if="can('system.user')" class="btn btn-primary" type="button" @click="openCreate">
          新建用户
        </button>
      </div>
    </div>

    <section class="card">
      <form class="filters" @submit.prevent="applyFilters">
        <input v-model="filters.keyword" class="input grow" placeholder="账号或姓名" />
        <select v-model="filters.status" class="select">
          <option value="">全部状态</option>
          <option v-for="(name, code) in USER_STATUS" :key="code" :value="code">{{ name }}</option>
        </select>
        <button class="btn btn-primary" type="submit">查询</button>
        <button class="btn" type="button" @click="filters.keyword = ''; filters.status = ''; applyFilters()">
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
        <strong>没有匹配的用户</strong>
        调整筛选条件，或新建用户
      </div>
      <div v-else class="table-wrap">
        <table class="data" style="min-width: 860px">
          <thead>
            <tr>
              <th>用户</th>
              <th>角色</th>
              <th>状态</th>
              <th>最近登录</th>
              <th style="text-align: right">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="user in items" :key="user.id">
              <td>
                <div class="cell-main">
                  {{ user.displayName }}
                  <span v-if="user.id === auth.user?.id" class="tag tag-plain" style="margin-left: 4px">我</span>
                </div>
                <div class="cell-sub mono">{{ user.username }}</div>
              </td>
              <td>
                <span v-for="role in user.roles" :key="role" class="tag tag-blue tag-plain" style="margin: 0 4px 3px 0">
                  {{ label(ROLE_NAMES, role) }}
                </span>
              </td>
              <td>
                <StatusTag :status="user.status" :label="label(USER_STATUS, user.status)" />
                <div v-if="user.mustChangePassword" class="cell-sub">待改密</div>
              </td>
              <td class="cell-sub">{{ user.lastLoginAt ? fmtDateTime(user.lastLoginAt) : '从未登录' }}</td>
              <td>
                <div class="row-actions">
                  <button class="btn btn-sm btn-ghost" type="button" @click="openEdit(user)">编辑</button>
                  <button class="btn btn-sm btn-ghost" type="button" @click="resetTarget = user">
                    重置密码
                  </button>
                  <button class="btn btn-sm btn-ghost" type="button" @click="openSessions(user)">会话</button>
                  <button
                    v-if="user.id !== auth.user?.id"
                    class="btn btn-sm btn-ghost"
                    type="button"
                    @click="logoutTarget = user"
                  >
                    强制下线
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <Pager v-if="!loading && !error && items.length > 0" :total="total" :page="page" :size="size" @update:page="goPage" />
    </section>

    <Modal :open="showForm" :title="editing ? '编辑用户' : '新建用户'" wide @close="showForm = false">
      <div class="form-grid">
        <div v-if="!editing" class="field">
          <label>账号</label>
          <input v-model="form.username" class="input" maxlength="64" placeholder="字母、数字、点、下划线或短横线" />
        </div>
        <div v-if="!editing" class="field">
          <label>初始密码</label>
          <input v-model="form.password" class="input" type="password" autocomplete="new-password" />
          <span class="hint">至少 10 位；首次登录强制修改</span>
        </div>
        <div class="field">
          <label>姓名</label>
          <input v-model="form.displayName" class="input" maxlength="100" />
        </div>
        <div v-if="editing" class="field">
          <label>状态</label>
          <select v-model="form.status" class="select" :disabled="isSelf">
            <option v-for="(name, code) in USER_STATUS" :key="code" :value="code">{{ name }}</option>
          </select>
          <span v-if="isSelf" class="hint">不能停用自己的账号</span>
        </div>
        <div class="field">
          <label>手机</label>
          <input v-model="form.phone" class="input" maxlength="32" />
        </div>
        <div class="field">
          <label>邮箱</label>
          <input v-model="form.email" class="input" type="email" maxlength="128" />
        </div>
        <div class="field full">
          <label>角色</label>
          <div class="perm-grid">
            <label v-for="role in roles" :key="role.id" class="check">
              <input
                type="checkbox"
                :checked="form.roleCodes.includes(role.code)"
                :disabled="isSelf"
                @change="toggleRole(role.code)"
              />
              <span>
                {{ role.name }}
                <code>{{ role.code }}</code>
              </span>
            </label>
          </div>
          <span v-if="isSelf" class="hint">不能修改自己的角色，避免把自己锁在权限外</span>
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

    <Modal :open="!!resetTarget" title="重置密码" @close="resetTarget = null; resetResult = null">
      <template v-if="!resetResult">
        <p class="page-sub">
          将为 <strong>{{ resetTarget?.displayName }}</strong>
          生成新的临时密码；该用户全部会话会立即失效，下次登录必须修改密码。
        </p>
        <div class="inline-note warn" style="margin-top: 12px">
          请通过安全渠道把临时密码交给用户，页面关闭后无法再次查看。
        </div>
      </template>
      <template v-else>
        <p class="page-sub">临时密码（仅显示一次）：</p>
        <div class="attach-row" style="margin-top: 10px">
          <span class="mono" style="font-size: 16px; letter-spacing: 0.04em">
            {{ resetResult.temporaryPassword }}
          </span>
          <button class="btn btn-sm" type="button" @click="copyPassword">复制</button>
        </div>
      </template>
      <template #footer>
        <template v-if="!resetResult">
          <button class="btn" type="button" @click="resetTarget = null">取消</button>
          <button class="btn btn-primary" type="button" :disabled="resetBusy" @click="resetPassword">
            {{ resetBusy ? '重置中…' : '确认重置' }}
          </button>
        </template>
        <template v-else>
          <button class="btn" type="button" @click="resetTarget = null; resetResult = null">完成</button>
        </template>
      </template>
    </Modal>

    <Modal
      :open="!!sessionsTarget"
      :title="`活跃会话 - ${sessionsTarget?.displayName ?? ''}`"
      @close="sessionsTarget = null"
    >
      <div v-if="sessionsLoading" class="loading-line">加载中…</div>
      <div v-else-if="sessions.length === 0" class="empty" style="padding: 24px">当前没有活跃会话</div>
      <div v-else class="attach-list">
        <div v-for="session in sessions" :key="session.id" class="attach-row">
          <div>
            <div class="mono">{{ session.id }}</div>
            <div class="attach-meta">最近请求：{{ fmtDateTime(session.lastRequest) }}</div>
          </div>
          <span class="tag" :class="session.expired ? 'tag-red' : 'tag-green'">
            {{ session.expired ? '已过期' : '活跃' }}
          </span>
        </div>
      </div>
      <div class="inline-note" style="margin-top: 12px">
        会话标识在服务端做哈希截断，不返回原始 Session ID 或令牌。
      </div>
      <template #footer>
        <button class="btn" type="button" @click="sessionsTarget = null">关闭</button>
      </template>
    </Modal>

    <Modal :open="!!logoutTarget" title="强制下线" @close="logoutTarget = null">
      <p class="page-sub">
        将立即注销 <strong>{{ logoutTarget?.displayName }}</strong> 的全部会话。用户可重新登录。
      </p>
      <template #footer>
        <button class="btn" type="button" @click="logoutTarget = null">取消</button>
        <button class="btn btn-danger" type="button" :disabled="logoutBusy" @click="confirmLogout">
          {{ logoutBusy ? '提交中…' : '确认下线' }}
        </button>
      </template>
    </Modal>
  </div>
</template>
