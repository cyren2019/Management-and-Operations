<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { login } from '../stores/auth'
import { toast } from '../stores/toast'

const route = useRoute()
const router = useRouter()

const username = ref('')
const password = ref('')
const error = ref('')
const busy = ref(false)

function safeRedirect(): string {
  const target = String(route.query.redirect ?? '')
  if (target.startsWith('/') && !target.startsWith('//')) return target
  return '/dashboard'
}

async function submit() {
  error.value = ''
  if (!username.value.trim() || !password.value) {
    error.value = '请输入用户名和密码'
    return
  }
  busy.value = true
  try {
    const user = await login(username.value.trim(), password.value)
    toast(`欢迎回来，${user.displayName}`, 'info')
    if (user.mustChangePassword) {
      await router.replace('/change-password')
    } else {
      await router.replace(safeRedirect())
    }
  } catch (e) {
    error.value =
      e instanceof Error && e.message ? e.message : '登录失败，请检查用户名和密码'
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="login-shell">
    <section class="login-brand">
      <div class="brand">
        <div class="brand-mark">经</div>
        <div class="brand-text">
          <div class="brand-name">经营管家</div>
          <div class="brand-sub">Department Operations</div>
        </div>
      </div>

      <div>
        <h1 class="login-headline">把项目、合同与经营数据<br />放在<em>同一张桌子</em>上。</h1>
        <p class="login-sub">
          以项目为业务载体、合同为交易主线，连接预算、成本、收入与资金回款。部门经营管理平台一期，
          供内网使用，不替代财务核算系统。
        </p>
      </div>

      <div class="login-meta">M1 · 项目 / 合同 / 用户与权限 / 附件</div>
    </section>

    <section class="login-panel">
      <form class="login-card" @submit.prevent="submit">
        <h2>登录</h2>
        <p class="page-sub">请使用部门账号登录。首次登录或重置密码后需修改密码。</p>

        <div class="field">
          <label for="username">用户名</label>
          <input
            id="username"
            v-model="username"
            class="input"
            autocomplete="username"
            autofocus
            placeholder="如：zhangsan"
          />
        </div>

        <div class="field">
          <label for="password">密码</label>
          <input
            id="password"
            v-model="password"
            class="input"
            type="password"
            autocomplete="current-password"
            placeholder="请输入密码"
          />
        </div>

        <div v-if="error" class="form-error" style="margin: 4px 0 10px">{{ error }}</div>

        <button class="btn btn-primary" type="submit" :disabled="busy">
          {{ busy ? '登录中…' : '登录' }}
        </button>

        <p class="login-foot">
          连续 5 次密码错误将锁定账号，20 次失败将限制当前 IP。如账号被锁，请联系经营管理员。
        </p>
      </form>
    </section>
  </div>
</template>
