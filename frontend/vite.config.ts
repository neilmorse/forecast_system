import vue from '@vitejs/plugin-vue'
import { configDefaults, defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [vue()],
  preview: { port: 4173, strictPort: true },
  server: {
    port: 4173,
    strictPort: true,
    proxy: {
      '^/api(?:/|$)': process.env.GATEWAY_URL ?? 'http://127.0.0.1:30081',
    },
  },
  test: {
    environment: 'jsdom',
    exclude: [...configDefaults.exclude, 'tests/e2e/**'],
  },
})
