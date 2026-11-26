<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import Icon from '../components/Icon.vue'
import { renderMarkdown } from '../lib/markdown'
import { MOCK_HELP } from '../lib/mock'
import { pushBack, popBack } from '../lib/backstack'
import * as B from '../lib/bridge'

/**
 * 使用手册。
 *
 * 内容托管在 Gitee（`docs/HELP.md`），**不进安装包**：手册要能随时修，发版不该被一句文案绑住。
 * 取回策略与原生页一致：先端缓存，再后台拉最新；拉失败但本地有内容就继续显示，只标一句"离线"。
 *
 * 为什么不直接让 WebView 去 fetch 那个地址：Gitee 的 raw 不带 CORS 头，跨域会被拦。
 * 下载留在原生（它已经有 UA、超时、缓存那套逻辑），这里只管渲染。
 */
const props = defineProps({
  data: { type: Object, required: true },
})

const emit = defineEmits(['close'])

const text = ref('')
const time = ref(0)
const source = ref('Gitee · docs/HELP.md')
const loading = ref(true)
const error = ref('')
const offline = ref(false)

const html = computed(() => renderMarkdown(text.value))

function fmt(ms) {
  if (!ms) return ''
  const d = new Date(ms)
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

const stamp = computed(() => (time.value ? `更新于 ${fmt(time.value)}` : ''))

const close = () => emit('close')

function applyDoc(doc) {
  if (!doc) return false
  if (typeof doc.text === 'string' && doc.text.trim()) text.value = doc.text
  if (doc.time) time.value = doc.time
  if (doc.source) source.value = doc.source
  return !!text.value
}

function pull() {
  if (!B.isNative()) {
    // 浏览器预览：没有原生去拉，用一段示例文档把版式撑起来
    text.value = MOCK_HELP
    loading.value = false
    return
  }
  B.fetchHelp()
}

onMounted(() => {
  pushBack(close)

  B.onHelp((res) => {
    loading.value = false
    if (res.ok) {
      applyDoc(res)
      offline.value = false
      error.value = ''
      return
    }
    // 拉失败但手上有缓存：照常读，只在来源条上标「离线」
    if (text.value) {
      offline.value = true
      error.value = ''
    } else {
      error.value = res.message || '拉取文档失败'
    }
  })

  if (!B.isNative()) {
    pull()
    return
  }

  const cached = B.helpDoc()
  if (applyDoc(cached)) {
    loading.value = false
    pull()
  } else {
    // 没有缓存：先转圈，等网络
    pull()
  }
})

onBeforeUnmount(() => {
  popBack(close)
  B.onHelp(null)
})
</script>

<template>
  <!-- 同 Sheet：挂到 body，避开 .app 的 overflow 和页面切换动画给出的包含块 -->
  <Teleport to="body">
    <div class="help-screen">
      <header class="topbar help-head">
        <div class="grow">
          <div class="cap">使用手册</div>
          <h1 class="h1" style="margin-top: 4px">帮助</h1>
        </div>
        <button v-ripple type="button" class="icon-btn raised-sm press" @click="pull">
          <Icon name="refresh" :size="18" />
        </button>
      </header>

      <div class="help-body">
        <div class="wrap">
          <div class="help-meta">
            <span class="chip inset-sm">
              <Icon name="book" :size="14" />
              {{ source }}
            </span>
            <span v-if="stamp" class="cap-3">{{ stamp }}</span>
            <span v-if="offline" class="badge warn">离线</span>
          </div>

          <section v-if="loading && !text" class="card raised">
            <div class="empty"><span class="spin" />正在读取手册…</div>
          </section>

          <section v-else-if="error && !text" class="card raised">
            <div class="empty">
              <Icon name="help" :size="26" style="color: var(--ink-3)" />
              <div style="margin-top: 8px">{{ error }}</div>
              <button v-ripple type="button" class="btn primary" style="margin-top: 14px" @click="pull">重试</button>
            </div>
          </section>

          <article v-else class="card raised md" v-html="html" />
        </div>
      </div>
    </div>
  </Teleport>
</template>
