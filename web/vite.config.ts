import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

// A api só aceita a origem http://localhost:3000: em outra porta, toda chamada falharia
const server = { port: 3000, strictPort: true }

export default defineConfig({
  plugins: [react()],
  server,
  preview: server,
  build: {
    // Arquivos pequenos virariam data: dentro do CSS, que a Content-Security-Policy recusa
    assetsInlineLimit: 0,
  },
  test: {
    environment: 'jsdom',
  },
})
