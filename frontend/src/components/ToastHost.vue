<script setup lang="ts">
import { toasts, dismissToast } from '../stores/toast'
</script>

<template>
  <div class="toast-stack" aria-live="polite">
    <div
      v-for="item in toasts"
      :key="item.id"
      class="toast"
      :class="item.kind"
      @click="dismissToast(item.id)"
    >
      {{ item.message }}
    </div>
  </div>
</template>
