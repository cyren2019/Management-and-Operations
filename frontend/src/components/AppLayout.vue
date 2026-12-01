<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { auth, can, logout } from '../stores/auth'
import { ROLE_NAMES, label } from '../lib/labels'
import { toast } from '../stores/toast'

const route = useRoute()
const router = useRouter()

interface NavItem {
  to: string
  text: string
  show: boolean
}

const groups = computed(() =>
  [
    {
      label: '总览',
      items: [{ to: '/dashboard', text: '经营驾驶舱', show: can('dashboard.view') }],
    },
    {
      label: '业务',
      items: [
        { to: '/projects', text: '项目管理', show: can('project.view') },
        { to: '/contracts', text: '合同管理', show: can('contract.view') },
        {
          to: '/relations',
          text: '关联图谱',
          show: can('project.view') && can('contract.view') && can('contract.graph'),
        },
      ],
    },
    {
      label: '系统',
      items: [
        { to: '/system/users', text: '用户管理', show: can('system.user') },
        { to: '/system/roles', text: '角色权限', show: can('system.user') },
        { to: '/system/counterparties', text: '往来单位', show: can('contract.view') },
        { to: '/system/dictionaries', text: '数据字典', show: true },
      ],
    },
  ]
    .map((group) => ({ ...group, items: group.items.filter((item) => item.show) }))
    .filter((group) => group.items.length > 0),
)

const initial = computed(() => auth.user?.displayName?.slice(0, 1) ?? '?')
const roleText = computed(
  () => auth.user?.roles.map((role) => label(ROLE_NAMES, role)).join(' · ') ?? '',
)
const pageTitle = computed(() => String(route.meta.title ?? ''))

async function onLogout() {
  await logout()
  toast('已退出登录', 'info')
  await router.replace('/login')
}
</script>

<template>
  <div class="app-shell">
    <aside class="sidebar">
      <div class="brand">
        <div class="brand-mark">经</div>
        <div class="brand-text">
          <div class="brand-name">经营管家</div>
          <div class="brand-sub">Operations</div>
        </div>
      </div>

      <nav>
        <div v-for="group in groups" :key="group.label" class="nav-group">
          <div class="nav-label">{{ group.label }}</div>
          <RouterLink v-for="item in group.items" :key="item.to" :to="item.to" class="nav-link">
            <span class="nav-dot" />
            <span class="nav-text">{{ item.text }}</span>
          </RouterLink>
        </div>
      </nav>

      <div class="sidebar-foot">一期 · 内网版<br />数据截至以查询结果为准</div>
    </aside>

    <div class="main-col">
      <header class="topbar">
        <div class="topbar-title">{{ pageTitle }}</div>
        <div class="topbar-user">
          <div class="avatar">{{ initial }}</div>
          <div>
            <div style="font-size: 12.5px; font-weight: 600">
              {{ auth.user?.displayName }}
            </div>
            <div class="cell-sub">{{ roleText }}</div>
          </div>
          <button class="btn btn-sm" type="button" @click="onLogout">退出</button>
        </div>
      </header>
      <main class="content">
        <slot />
      </main>
    </div>
  </div>
</template>
