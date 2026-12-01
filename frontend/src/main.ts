import { createApp } from 'vue'
import App from './App.vue'
import router from './router'
import { onUnauthorized } from './api/http'
import { clearAuth } from './stores/auth'
import './styles/base.css'

onUnauthorized(() => {
  clearAuth()
  const current = router.currentRoute.value
  // During the very first navigation the route is still unresolved; the
  // beforeEach guard will redirect to /login. Navigating here as well would
  // cancel that guard and leave an empty layout shell on screen.
  if (current.matched.length === 0 || current.name === 'login') return
  void router.replace({ name: 'login', query: { redirect: current.fullPath } })
})

createApp(App).use(router).mount('#app')
