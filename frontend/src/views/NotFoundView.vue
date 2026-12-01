<script setup lang="ts">
import { RouterLink } from 'vue-router'
</script>

<template>
  <div style="min-height: 100vh; display: grid; place-items: center; background: var(--canvas)">
    <div class="card card-pad" style="text-align: center; max-width: 420px">
      <h1 style="font-size: 22px; margin-bottom: 6px">页面不存在</h1>
      <p class="page-sub">地址可能已变更，或当前账号没有访问权限。</p>
      <RouterLink class="btn btn-primary" to="/dashboard" style="margin-top: 16px">
        返回驾驶舱
      </RouterLink>
    </div>
  </div>
</template>
