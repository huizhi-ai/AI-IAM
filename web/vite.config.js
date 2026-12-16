import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import { normalizeBase } from './src/utils/baseUrl.js'

const IAM_BACKEND = 'http://localhost:8010'

// 部署前缀：不设置时为 '/'（本地开发、直连 8010 都和以前一样）。
// 走网关时打包传 VITE_BASE=/iam/（或放进 .env.<mode> 用 --mode 打包），
// 页面、静态资源、路由和接口请求都会带上这个前缀，网关转发时去掉前缀。
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), 'VITE_')
  const base = normalizeBase(env.VITE_BASE)

  const proxy = {
    '/api': IAM_BACKEND
  }
  if (base !== '/') {
    // 本地模拟网关：/iam/api、/iam/oauth 去掉前缀后转给 8010
    const prefix = base.slice(0, -1)
    for (const p of ['api', 'oauth']) {
      proxy[`${base}${p}`] = {
        target: IAM_BACKEND,
        rewrite: (path) => path.slice(prefix.length)
      }
    }
  }

  return {
    base,
    plugins: [vue()],
    build: {
      chunkSizeWarningLimit: 1000,
      rollupOptions: {
        output: {
          manualChunks: {
            'vue-vendor': ['vue', 'vue-router'],
            'element-plus': ['element-plus']
          }
        }
      }
    },
    server: {
      host: true,
      port: 8011,
      strictPort: true,
      proxy
    },
    preview: {
      port: 8011,
      strictPort: true
    }
  }
})