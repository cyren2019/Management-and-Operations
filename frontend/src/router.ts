import { createRouter, createWebHistory } from 'vue-router'
import { ensureLoaded, auth } from './stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('./views/LoginView.vue'),
      meta: { public: true, layout: 'plain', title: '登录' },
    },
    {
      path: '/change-password',
      name: 'change-password',
      component: () => import('./views/ChangePasswordView.vue'),
      meta: { layout: 'plain', title: '修改密码' },
    },
    {
      path: '/',
      redirect: '/dashboard',
    },
    {
      path: '/dashboard',
      name: 'dashboard',
      component: () => import('./views/DashboardView.vue'),
      meta: { title: '经营驾驶舱', permission: 'dashboard.view' },
    },
    {
      path: '/projects',
      name: 'projects',
      component: () => import('./views/ProjectListView.vue'),
      meta: { title: '项目管理', permission: 'project.view' },
    },
    {
      path: '/projects/:id',
      name: 'project-detail',
      component: () => import('./views/ProjectDetailView.vue'),
      meta: { title: '项目详情', permission: 'project.view' },
    },
    {
      path: '/contracts',
      name: 'contracts',
      component: () => import('./views/ContractListView.vue'),
      meta: { title: '合同管理', permission: 'contract.view' },
    },
    {
      path: '/contracts/:id',
      name: 'contract-detail',
      component: () => import('./views/ContractDetailView.vue'),
      meta: { title: '合同详情', permission: 'contract.view' },
    },
    {
      path: '/relations',
      name: 'relations',
      component: () => import('./views/RelationGraphView.vue'),
      meta: {
        title: '关联图谱',
        permissions: ['project.view', 'contract.view', 'contract.graph'],
      },
    },
    {
      path: '/system/users',
      name: 'users',
      component: () => import('./views/UsersView.vue'),
      meta: { title: '用户与角色', permission: 'system.user' },
    },
    {
      path: '/system/roles',
      name: 'roles',
      component: () => import('./views/RolesView.vue'),
      meta: { title: '角色权限', permission: 'system.user' },
    },
    {
      path: '/system/counterparties',
      name: 'counterparties',
      component: () => import('./views/CounterpartyListView.vue'),
      meta: { title: '往来单位', permission: 'contract.view' },
    },
    {
      path: '/system/dictionaries',
      name: 'dictionaries',
      component: () => import('./views/DictionariesView.vue'),
      meta: { title: '数据字典' },
    },
    {
      path: '/:pathMatch(.*)*',
      name: 'not-found',
      component: () => import('./views/NotFoundView.vue'),
      meta: { title: '页面不存在', layout: 'plain' },
    },
  ],
})

router.beforeEach(async (to) => {
  if (to.meta.public) return true
  await ensureLoaded()
  if (!auth.user) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  if (auth.user.mustChangePassword && to.name !== 'change-password') {
    return { name: 'change-password' }
  }
  const required = (
    (to.meta.permissions as string[] | undefined) ??
    (to.meta.permission ? [to.meta.permission as string] : [])
  )
  if (required.some((permission) => !auth.user!.permissions.includes(permission))) {
    return { name: 'dashboard' }
  }
  return true
})

export default router
