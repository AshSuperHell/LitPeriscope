import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

/**
 * 产物直接落进 Android 的 assets。
 *
 * base 必须是 './'：WebView 用 WebViewAssetLoader 从
 * https://appassets.androidplatform.net/assets/www/ 加载，
 * 绝对路径 '/' 会指到域名根上，白屏。
 *
 * 不产出 sourcemap：它会把整个 src 塞进 APK，且没法从 assets 里按需删。
 */
export default defineConfig({
  plugins: [vue()],
  base: './',
  build: {
    outDir: '../app/src/main/assets/www',
    emptyOutDir: true,
    sourcemap: false,
    target: 'es2019',
    cssCodeSplit: false,
    assetsInlineLimit: 4096,
  },
  server: {
    host: '127.0.0.1',
    port: 5273,
  },
})
