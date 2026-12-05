import react from '@vitejs/plugin-react'
import { defineConfig, loadEnv } from 'vite'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), 'RITUNEX_')
  return {
    plugins: [react()],
    server: {
      host: '127.0.0.1',
      port: 5173,
      strictPort: true,
      proxy: {
        '/api/v1': {
          target: env.RITUNEX_API_TARGET || 'http://127.0.0.1:8080',
          // Preserve the browser-facing host for Spring's origin checks.
          changeOrigin: false,
        },
      },
    },
  }
})
