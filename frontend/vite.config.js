import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

const backend = process.env.ACG_BACKEND_URL || 'http://127.0.0.1:8088'
export default defineConfig({
  plugins: [vue()],
  server: { host: '127.0.0.1', port: 5173, strictPort: true, proxy: { '/api': backend } },
  preview: { host: '127.0.0.1', port: 5173, strictPort: true, proxy: { '/api': backend } },
})
