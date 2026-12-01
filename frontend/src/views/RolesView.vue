<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { roleApi } from '../api'
import type { Permission, Role } from '../api/types'
import { auth } from '../stores/auth'
import { PERMISSION_MODULES } from '../lib/labels'
import { toast } from '../stores/toast'

const roles = ref<Role[]>([])
const permissions = ref<Permission[]>([])
const selectedId = ref<number | null>(null)
const checked = ref<string[]>([])
const loading = ref(true)
const saving = ref(false)
const keyword = ref('')

const selected = computed(() => roles.value.find((role) => role.id === selectedId.value) ?? null)
const immutable = computed(() => selected.value?.code === 'OPS_ADMIN')
const dirty = computed(() => {
  if (!selected.value) return false
  const current = [...selected.value.permissions].sort().join(',')
  const next = [...checked.value].sort().join(',')
  return current !== next
})

const TYPE_ORDER: Record<string, number> = { MENU: 0, ACTION: 1, AUDIT: 2 }
const TYPE_NAMES: Record<string, string> = { MENU: '菜单', ACTION: '操作', AUDIT: '审核' }

const groups = computed(() => {
  const text = keyword.value.trim().toLowerCase()
  const filtered = text
    ? permissions.value.filter(
        (item) =>
          item.code.toLowerCase().includes(text) || item.name.toLowerCase().includes(text),
      )
    : permissions.value
  const map = new Map<string, Permission[]>()
  for (const item of filtered) {
    const list = map.get(item.module) ?? []
    list.push(item)
    map.set(item.module, list)
  }
  return [...map.entries()].map(([module, items]) => ({
    module,
    name: PERMISSION_MODULES[module] ?? module,
    items: [...items].sort(
      (a, b) => (TYPE_ORDER[a.type] ?? 9) - (TYPE_ORDER[b.type] ?? 9) || a.sortNo - b.sortNo,
    ),
  }))
})

function typeName(type: string) {
  return TYPE_NAMES[type] ?? type
}

function selectRole(role: Role) {
  if (dirty.value && !window.confirm('当前角色有未保存的权限修改，确定切换？')) return
  selectedId.value = role.id
  checked.value = [...role.permissions]
}

function isChecked(code: string) {
  return checked.value.includes(code)
}

function toggle(code: string, value: boolean) {
  if (value) {
    if (!checked.value.includes(code)) checked.value.push(code)
  } else {
    checked.value = checked.value.filter((item) => item !== code)
  }
}

async function save() {
  if (!selected.value || immutable.value) return
  saving.value = true
  try {
    const updated = await roleApi.updatePermissions(selected.value.id, checked.value)
    const index = roles.value.findIndex((role) => role.id === updated.id)
    if (index >= 0) roles.value[index] = updated
    checked.value = [...updated.permissions]
    const affected = auth.user?.roles.includes(updated.code)
    toast(
      affected
        ? '权限已保存，持有该角色的用户（含当前账号）需重新登录'
        : '权限已保存，持有该角色的用户需重新登录',
    )
  } catch (e) {
    toast(e instanceof Error ? e.message : '保存失败', 'error')
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  loading.value = true
  try {
    const [roleRows, permissionRows] = await Promise.all([
      roleApi.list(),
      roleApi.permissions(),
    ])
    roles.value = roleRows
    permissions.value = permissionRows
    if (roleRows.length > 0) selectRole(roleRows[0])
  } catch (e) {
    toast(e instanceof Error ? e.message : '角色数据加载失败', 'error')
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <h1>用户与角色</h1>
        <p class="page-sub">角色决定权限点，数据范围由角色 × 模块策略决定；修改权限会吊销相关会话。</p>
      </div>
    </div>

    <div v-if="loading" class="loading-line">加载中…</div>
    <section v-else class="card">
      <div class="role-layout">
        <div class="role-list">
          <div v-for="role in roles" :key="role.id">
            <button
              class="role-item"
              :class="{ active: role.id === selectedId }"
              type="button"
              @click="selectRole(role)"
            >
              <div class="rn">{{ role.name }}</div>
              <div class="rc mono">{{ role.code }}</div>
            </button>
          </div>
        </div>

        <div class="tab-body">
          <div style="display: flex; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-bottom: 14px">
            <div>
              <div class="card-title">{{ selected?.name }}</div>
              <div class="card-hint">
                {{ selected?.description || '未填写角色说明' }} · 已选 {{ checked.length }} 项
              </div>
            </div>
            <div class="actions">
              <input v-model="keyword" class="input" style="width: 220px" placeholder="搜索权限名称或编码" />
              <button
                class="btn btn-primary"
                type="button"
                :disabled="!dirty || saving || immutable"
                @click="save"
              >
                {{ saving ? '保存中…' : dirty ? '保存权限' : '已保存' }}
              </button>
            </div>
          </div>

          <div v-if="immutable" class="inline-note warn" style="margin-bottom: 14px">
            OPS_ADMIN 是系统管理员角色，固定拥有全部权限，不允许修改，避免把管理入口锁死。
          </div>
          <div v-else class="inline-note" style="margin-bottom: 14px">
            保存后，所有持有「{{ selected?.name }}」角色的在线用户都会在下一次请求时被要求重新登录。
          </div>

          <div v-for="group in groups" :key="group.module" class="perm-group">
            <h4>{{ group.name }}</h4>
            <div class="perm-grid">
              <label v-for="item in group.items" :key="item.code" class="check">
                <input
                  type="checkbox"
                  :checked="isChecked(item.code)"
                  :disabled="immutable"
                  @change="toggle(item.code, ($event.target as HTMLInputElement).checked)"
                />
                <span>
                  {{ item.name }}
                  <code>{{ typeName(item.type) }} · {{ item.code }}</code>
                </span>
              </label>
            </div>
          </div>
          <div v-if="groups.length === 0" class="empty">没有匹配的权限点</div>
        </div>
      </div>
    </section>
  </div>
</template>
