import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', '')
  return {
    plugins: [vue()],
    optimizeDeps: {
      include: ['@antv/g6'],
    },
    server: {
      port: 8089,
      watch: {
        // Docker Desktop 的 bind mount 在部分平台上收不到 inotify 事件，用轮询保证热更新。
        usePolling: env.VITE_USE_POLLING === 'true',
      },
      proxy: {
        '/api': {
          target: env.VITE_PROXY_TARGET || 'http://localhost:10080',
          changeOrigin: true,
        },
      },
    },
    preview: {
      port: 8089,
    },
  }
})
