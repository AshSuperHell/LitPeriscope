<script setup>
import { computed, onMounted, ref } from 'vue'
import DetailPage from '../../components/DetailPage.vue'
import Icon from '../../components/Icon.vue'
import * as B from '../../lib/bridge'

/**
 * 统一身份诊断日志查看页：用于观察 CAS / 校园卡 / 电费会话的实际存活与续期链路。
 */
const emit = defineEmits(['close', 'action'])

const MOCK_LOG = [
  '11-26 11:05:10.120 [Restore] cardBound=true zhydBound=true ids=TGC,SOURCEID_TGC ecard=JSESSIONID zhyd=JSESSIONID',
  '11-26 11:05:10.580 [CardService] fetch ok code=200 ms=142',
  '11-26 11:05:10.890 [ZhydService] fetch ok code=200 ms=98',
].join('\n')

const text = ref('')
const copied = ref(false)
let copiedTimer = 0

const lines = computed(() => (text.value ? text.value.trimEnd().split('\n') : []))

function reload() {
  text.value = B.isNative() ? B.authLog() : MOCK_LOG
}

async function copyAll() {
  if (!text.value) return
  let ok = false
  if (B.isNative()) {
    ok = B.copyText(text.value)
  } else if (navigator?.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(text.value)
      ok = true
    } catch {
      ok = false
    }
  }
  if (ok) {
    copied.value = true
    clearTimeout(copiedTimer)
    copiedTimer = setTimeout(() => {
      copied.value = false
    }, 1800)
    if (B.isNative()) B.toast('已复制诊断日志')
  }
}

function clearAll() {
  if (B.isNative()) B.clearAuthLog()
  text.value = ''
  if (B.isNative()) B.toast('已清空诊断日志')
}

function exportLog() {
  if (!text.value) return
  if (B.isNative()) {
    B.exportAuthLog()
    return
  }
  const blob = new Blob([text.value], { type: 'text/plain;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = 'luolit-auth-log.txt'
  a.click()
  URL.revokeObjectURL(url)
}

function shareLog() {
  if (!text.value) return
  if (B.isNative()) B.shareAuthLog()
  else exportLog()
}

onMounted(reload)
</script>

<template>
  <DetailPage title="统一身份日志" @close="$emit('close')">
    <section class="card raised">
      <div class="card-head">
        <h2 class="h3">会话诊断与脱敏说明</h2>
        <span class="cap-3">{{ lines.length }} 条</span>
      </div>
      <p class="lesson-meta" style="margin: 0; line-height: 1.55">
        记录统一身份认证、校园卡与寝室电费的登录、刷新、CAS 换票与失效现场。日志已严格脱敏，只保留 Cookie 键名、域名路径、HTTP 状态码与耗时，不包含密码、学号或 Cookie 明文。
      </p>

      <div class="row" style="margin-top: 14px; gap: 10px; flex-wrap: wrap">
        <button v-ripple type="button" class="btn ghost press" style="height: 34px" @click="reload">
          <Icon name="refresh" :size="15" />
          刷新
        </button>
        <button
          v-ripple
          type="button"
          class="btn primary press"
          style="height: 34px"
          :disabled="!text"
          @click="exportLog"
        >
          <Icon name="download" :size="15" />
          导出文件
        </button>
        <button
          v-ripple
          type="button"
          class="btn ghost press"
          style="height: 34px"
          :disabled="!text"
          @click="shareLog"
        >
          <Icon name="share" :size="15" />
          分享
        </button>
        <button
          v-ripple
          type="button"
          class="btn ghost press"
          style="height: 34px"
          :disabled="!text"
          @click="copyAll"
        >
          <Icon name="check" :size="15" />
          {{ copied ? '已复制' : '复制全部' }}
        </button>
        <button
          v-ripple
          type="button"
          class="btn danger press"
          style="height: 34px"
          :disabled="!text"
          @click="clearAll"
        >
          <Icon name="trash" :size="15" />
          清空
        </button>
      </div>
    </section>

    <section class="card raised">
      <pre v-if="text" class="auth-log-pre">{{ text }}</pre>
      <div v-else class="empty" style="padding: 28px 8px">
        暂无诊断日志，进行登录、下拉刷新或定时刷新后会自动记录。
      </div>
    </section>
  </DetailPage>
</template>

<style scoped>
.auth-log-pre {
  margin: 0;
  padding: 2px;
  max-height: calc(var(--app-h, 640px) * 0.58);
  overflow: auto;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 11.5px;
  line-height: 1.55;
  color: var(--ink-1);
  white-space: pre-wrap;
  word-break: break-all;
  user-select: text;
}
</style>
