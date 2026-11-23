import { computed, inject } from 'vue'

/**
 * 页头折叠。
 *
 * App.vue 在 setup 里 `provide(SCROLL, scrollY)`（.content 的 scrollTop），
 * 各页面的页头读它算一个 0→1 的折叠进度，挂到 `--hdr` 上 —— CSS 里
 * `calc(34px * (1 - 0.38 * var(--hdr)))` 这类写法就能"滚到哪缩到哪"。
 *
 * 为什么不用 scroll-driven animation（animation-timeline: scroll()）：
 * 效果一样，但那需要 @property 注册才能插值，旧 WebView 上一旦不支持，
 * 页头就永远保持展开态还不会报错，查起来没头绪。JS 算一个数字挂变量，
 * 支持面是"所有能跑这个 App 的 WebView"。
 */
export const SCROLL = Symbol('scroll')

/** 没有人 provide 时（纯浏览器预览、帮助页这类 Teleport 出去的层）给个哑源。 */
const FALLBACK = { value: 0 }

/**
 * @param range 滚过多少像素收完。大标题的页面用 64，概览那种本来就矮的页头传小些。
 * @returns 0→1 的进度，已按 2% 取整，滚动时不会每像素都触发一次重渲染。
 */
export function useHeadCollapse(range = 64) {
  const y = inject(SCROLL, FALLBACK)
  return computed(() => {
    const t = Math.max(0, Math.min(1, (y.value || 0) / range))
    return Math.round(t * 50) / 50
  })
}
