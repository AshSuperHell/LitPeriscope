<script setup>
import { computed } from 'vue'

/**
 * 单文件图标表。
 *
 * 不用图标库：整个 App 只需要 15 个线性图标，装一个包要多 200KB 和一次构建依赖；
 * 拟态的风格里图标是"刻在面上的细线"，统一 1.9 描边、24 网格就够。
 */
const props = defineProps({
  name: { type: String, required: true },
  size: { type: [Number, String], default: 20 },
  width: { type: [Number, String], default: 1.9 },
})

const PATHS = {
  home: '<path d="M4 10.6 12 4l8 6.6V20a1 1 0 0 1-1 1h-4.2v-6.2H9.2V21H5a1 1 0 0 1-1-1z"/>',
  calendar:
    '<rect x="3.5" y="5" width="17" height="15.5" rx="3.2"/><path d="M8 3.2v3.6M16 3.2v3.6M3.5 10h17"/>',
  chart: '<path d="M4 19.2V10M9.5 19.2V5.6M15 19.2v-5.4M20.5 19.2v-8.4"/>',
  gear:
    '<circle cx="12" cy="12" r="3.1"/><path d="M12 2.6v2.2M12 19.2v2.2M4.9 4.9l1.6 1.6M17.5 17.5l1.6 1.6M2.6 12h2.2M19.2 12h2.2M4.9 19.1l1.6-1.6M17.5 6.5l1.6-1.6"/>',
  moon: '<path d="M20.4 13.6A8.6 8.6 0 1 1 10.4 3.6a7 7 0 0 0 10 10z"/>',
  sun:
    '<circle cx="12" cy="12" r="4"/><path d="M12 2.4v2.2M12 19.4v2.2M4.4 4.4l1.6 1.6M18 18l1.6 1.6M2.4 12h2.2M19.4 12h2.2M4.4 19.6 6 18M18 6l1.6-1.6"/>',
  refresh: '<path d="M20 11.2A8 8 0 1 0 17.7 17"/><path d="M20.2 4.2v7h-7"/>',
  /* 刷新成功的对号 / 失效的锁 / 失败的三角：刷新胶囊的三态各用一枚 */
  check: '<path d="m5.4 12.6 4.4 4.4 8.8-9.2"/>',
  lock:
    '<rect x="5.4" y="10.4" width="13.2" height="10" rx="2.8"/><path d="M8.6 10.4V8a3.4 3.4 0 0 1 6.8 0v2.4"/>',
  alert:
    '<path d="M12 4.4 21.2 20H2.8z"/><path d="M12 10v4.3"/><circle cx="12" cy="17.2" r=".9" fill="currentColor" stroke="none"/>',
  pin:
    '<path d="M12 21s-6.4-5.8-6.4-10.4a6.4 6.4 0 0 1 12.8 0C18.4 15.2 12 21 12 21z"/><circle cx="12" cy="10.4" r="2.4"/>',
  clock: '<circle cx="12" cy="12" r="8.4"/><path d="M12 7.4V12l3 1.9"/>',
  search: '<circle cx="11" cy="11" r="6.4"/><path d="m15.8 15.8 4.2 4.2"/>',
  user: '<circle cx="12" cy="8.4" r="3.6"/><path d="M4.8 20a7.2 7.2 0 0 1 14.4 0"/>',
  'chevron-left': '<path d="m14.6 6-6 6 6 6"/>',
  'chevron-right': '<path d="m9.4 6 6 6-6 6"/>',
  'chevron-down': '<path d="m6 9.6 6 6 6-6"/>',
  'chevron-up': '<path d="m6 14.4 6-6 6 6"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  trash:
    '<path d="M4.6 7h14.8M9.4 7V5.2A1.6 1.6 0 0 1 11 3.6h2a1.6 1.6 0 0 1 1.6 1.6V7"/><path d="M6.4 7h11.2l-.9 12.1a1.8 1.8 0 0 1-1.8 1.7H9.1a1.8 1.8 0 0 1-1.8-1.7z"/>',
  pencil:
    '<path d="M4.6 19.4h3.6L19 8.6a2.3 2.3 0 0 0-3.2-3.2L4.6 16.2z"/><path d="M14.9 6.3l2.8 2.8"/>',
  logout:
    '<path d="M14 5.6V4.2A1.7 1.7 0 0 0 12.3 2.5h-6A1.7 1.7 0 0 0 4.6 4.2v15.6a1.7 1.7 0 0 0 1.7 1.7h6a1.7 1.7 0 0 0 1.7-1.7v-1.4"/><path d="M9.6 12H21M17.6 8.4 21.2 12l-3.6 3.6"/>',
  help:
    '<circle cx="12" cy="12" r="8.4"/><path d="M9.6 9.3a2.5 2.5 0 1 1 3.7 2.3c-.8.4-1.3 1-1.3 1.9v.3"/><circle cx="12" cy="17" r=".85" fill="currentColor" stroke="none"/>',
  download: '<path d="M12 4v11M7.6 10.6 12 15l4.4-4.4"/><path d="M4.6 19.6h14.8"/>',
  book:
    '<path d="M4.6 5.6a2.2 2.2 0 0 1 2.2-2.2h12.6v13.4H6.8a2.2 2.2 0 0 0-2.2 2.2z"/><path d="M4.6 5.6v11.8"/>',
  bell:
    '<path d="M6.4 15.2V10a5.6 5.6 0 0 1 11.2 0v5.2l1.6 2.2H4.8z"/><path d="M9.6 17.4a2.4 2.4 0 0 0 4.8 0"/>',
  share:
    '<circle cx="17.5" cy="5.5" r="2.3"/><circle cx="6.5" cy="12" r="2.3"/><circle cx="17.5" cy="18.5" r="2.3"/><path d="m8.6 10.9 6.8-4.2M8.6 13.1l6.8 4.2"/>',
  exam: '<rect x="5" y="3.6" width="14" height="17.2" rx="3"/><path d="M9.2 3.2h5.6v2.8H9.2zM8.4 11h7.2M8.4 15h4.6"/>',
  info: '<circle cx="12" cy="12" r="8.4"/><path d="M12 11v5.2"/><circle cx="12" cy="7.9" r=".9" fill="currentColor" stroke="none"/>',
  wallet: '<rect x="3" y="6" width="18" height="12.4" rx="3.2"/><path d="M3 10.4h18M16.4 14.6h1.6"/>',
  /* 上课：摊开的书。 */
  study:
    '<path d="M12 6.8C10 5.2 7.7 4.7 5 5v12.1c2.7-.3 5 .2 7 1.8 2-1.6 4.3-2.1 7-1.8V5c-2.7-.3-5 .2-7 1.8z"/><path d="M12 6.8v12.1"/>',
  /* 空闲：一杯咖啡。别用「月亮」，那会被读成夜间模式。 */
  coffee:
    '<path d="M4.4 7.2h11.4v5.4a4 4 0 0 1-4 4H8.4a4 4 0 0 1-4-4z"/><path d="M15.8 8.6h1.5a2.3 2.3 0 0 1 0 4.6h-1.5"/><path d="M3.2 20h14.4"/>',
  droplet:
    '<path d="M12 3.2s6.2 6.8 6.2 11a6.2 6.2 0 1 1-12.4 0c0-4.2 6.2-11 6.2-11z"/><path d="M9.6 15.2a2.6 2.6 0 0 0 2.4 2.4"/>',
  layout:
    '<rect x="3.5" y="4" width="17" height="16" rx="2.8"/><path d="M3.5 10h17M10.5 10v10"/>',
  shield:
    '<path d="M12 3.2 19.2 6v5.6c0 4.6-3 8.1-7.2 9.4-4.2-1.3-7.2-4.8-7.2-9.4V6z"/><path d="m9.4 12.2 1.8 1.8 3.6-3.8"/>',
  copy:
    '<rect x="9" y="9" width="11" height="11" rx="2.2"/><path d="M5.8 15H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v.8"/>',
}

const body = computed(() => PATHS[props.name] || '')
</script>

<template>
  <svg
    :width="size"
    :height="size"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    :stroke-width="width"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
    v-html="body"
  />
</template>
