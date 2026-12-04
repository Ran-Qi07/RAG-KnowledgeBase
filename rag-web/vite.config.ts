import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// 开发服务器配置：/api 代理到 Java 后端，前后端同源，避免跨域与 Cookie 问题
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: true,
      },
    },
  },
});
