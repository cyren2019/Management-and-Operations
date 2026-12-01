<script setup lang="ts">
import { computed } from 'vue'
import { toneOf, type Tone } from '../lib/labels'

const props = defineProps<{
  label: string
  status?: string
  tone?: Tone
}>()

const resolvedTone = computed<Tone>(() => props.tone ?? toneOf(props.status))
</script>

<template>
  <span class="tag" :class="`tag-${resolvedTone}`">{{ label }}</span>
</template>
