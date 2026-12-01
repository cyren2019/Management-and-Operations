<script setup lang="ts">
import { RouterView, useRoute } from 'vue-router'
import AppLayout from './components/AppLayout.vue'
import ToastHost from './components/ToastHost.vue'

const route = useRoute()
</script>

<template>
  <RouterView v-slot="{ Component }">
    <AppLayout v-if="route.meta.layout !== 'plain'">
      <component :is="Component" />
    </AppLayout>
    <component :is="Component" v-else />
  </RouterView>
  <ToastHost />
</template>
