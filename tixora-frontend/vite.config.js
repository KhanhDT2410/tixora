import { defineConfig, loadEnv } from 'vite'

export default defineConfig(({ mode }) => ({
  oxc: { jsx: { runtime: 'automatic' } },
  server: {
    host: 'localhost',
    port: Number(loadEnv(mode, process.cwd()).VITE_WEB_PORT || 5173),
  },
}))
