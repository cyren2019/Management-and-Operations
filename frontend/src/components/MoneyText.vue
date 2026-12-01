<script setup lang="ts">
import { computed } from 'vue'
import { fmtMoney } from '../lib/format'

const props = defineProps<{
  value: number | string | null | undefined
  blank?: string
}>()

const negative = computed(() => Number(props.value) < 0)
const text = computed(() =>
  props.value === null || props.value === undefined || props.value === ''
    ? (props.blank ?? '—')
    : fmtMoney(props.value),
)
</script>

<template>
  <span class="money" :class="{ negative }">{{ text }}</span>
</template>

<style scoped>
.money {
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.negative {
  color: var(--red);
}
</style>
