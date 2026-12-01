<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { authApi } from '../api'
import { clearAuth } from '../stores/auth'
import { toast } from '../stores/toast'

const router = useRouter()
const oldPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const error = ref('')
const busy = ref(false)

async function submit() {
  error.value = ''
  if (newPassword.value.length < 10) {
    error.value = '新密码至少 10 位'
    return
  }
  if (newPassword.value !== confirmPassword.value) {
    error.value = '两次输入的新密码不一致'
    return
  }
  busy.value = true
  try {
    await authApi.changePassword(oldPassword.value, newPassword.value)
    clearAuth()
    toast('密码已修改，请重新登录', 'info')
    await router.replace('/login')
  } catch (e) {
    error.value = e instanceof Error ? e.message : '修改失败'
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="login-shell" style="grid-template-columns: 1fr">
    <section class="login-panel">
      <form class="login-card" @submit.prevent="submit">
        <h2>修改密码</h2>
        <p class="page-sub">密码至少 10 位。修改后当前会话将失效，需要重新登录。</p>

        <div class="field">
          <label for="old">当前密码</label>
          <input id="old" v-model="oldPassword" class="input" type="password" autocomplete="current-password" />
        </div>
        <div class="field">
          <label for="new">新密码</label>
          <input id="new" v-model="newPassword" class="input" type="password" autocomplete="new-password" />
        </div>
        <div class="field">
          <label for="confirm">确认新密码</label>
          <input
            id="confirm"
            v-model="confirmPassword"
            class="input"
            type="password"
            autocomplete="new-password"
          />
        </div>

        <div v-if="error" class="form-error" style="margin: 4px 0 10px">{{ error }}</div>

        <button class="btn btn-primary" type="submit" :disabled="busy">
          {{ busy ? '提交中…' : '修改密码' }}
        </button>
      </form>
    </section>
  </div>
</template>
