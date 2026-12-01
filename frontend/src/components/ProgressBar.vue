<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{ value: number | string | null | undefined }>()

const percent = computed(() => {
  const n = Number(props.value)
  return Number.isFinite(n) ? Math.min(100, Math.max(0, n)) : 0
})
</script>

<template>
  <div>
    <div class="progress-label">
      <span>{{ percent.toFixed(percent % 1 === 0 ? 0 : 1) }}%</span>
    </div>
    <div class="progress"><span :style="{ width: percent + '%' }" /></div>
  </div>
</template>
