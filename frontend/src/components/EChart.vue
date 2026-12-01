<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { EChartsOption } from 'echarts'
import { echarts } from '../lib/chart'

const props = withDefaults(
  defineProps<{
    option: EChartsOption
    height?: string
  }>(),
  { height: '340px' },
)

const emit = defineEmits<{
  (event: 'chart-click', params: unknown): void
}>()

const el = ref<HTMLDivElement>()
let chart: ReturnType<typeof echarts.init> | null = null

function render() {
  chart?.setOption(props.option, true)
}

function resize() {
  chart?.resize()
}

onMounted(() => {
  if (!el.value) return
  const instance = echarts.init(el.value)
  chart = instance
  instance.on('click', (params) => emit('chart-click', params))
  render()
  window.addEventListener('resize', resize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', resize)
  chart?.dispose()
  chart = null
})

watch(() => props.option, render, { deep: true })
</script>

<template>
  <div ref="el" class="echart" :style="{ width: '100%', height }" />
</template>

<style scoped>
.echart {
  min-height: 220px;
}
</style>
