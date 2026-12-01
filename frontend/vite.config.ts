import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', '')
  return {
    plugins: [vue()],
    server: {
      port: 8089,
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
