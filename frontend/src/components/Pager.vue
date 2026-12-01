<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{
  total: number
  page: number
  size: number
}>()

const emit = defineEmits<{ 'update:page': [page: number] }>()

const pages = computed(() => Math.max(1, Math.ceil(props.total / props.size)))

function go(page: number) {
  const next = Math.min(Math.max(1, page), pages.value)
  if (next !== props.page) emit('update:page', next)
}
</script>

<template>
  <div class="pager">
    <span>共 {{ total }} 条 · 每页 {{ size }} 条</span>
    <div class="pager-btns">
      <button class="btn btn-sm" type="button" :disabled="page <= 1" @click="go(page - 1)">
        上一页
      </button>
      <span class="mono">{{ page }} / {{ pages }}</span>
      <button class="btn btn-sm" type="button" :disabled="page >= pages" @click="go(page + 1)">
        下一页
      </button>
    </div>
  </div>
</template>
