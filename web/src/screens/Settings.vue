<script setup>
import { computed, ref, watch } from 'vue'
import Icon from '../components/Icon.vue'
import Sheet from '../components/Sheet.vue'
import * as B from '../lib/bridge'
import AccountsPage from './settings/AccountsPage.vue'
import InterfacePage from './settings/InterfacePage.vue'
import LayoutPage from './settings/LayoutPage.vue'
import DavPage from './settings/DavPage.vue'
import AuthLogPage from './settings/AuthLogPage.vue'
import RemindersPage from './settings/RemindersPage.vue'
import SystemPage from './settings/SystemPage.vue'

/**
 * 设置。
 *
 * 一级页按使用动线拆为「同步状态」+ 4 个清晰分组：
 *  1. 账号与同步（账户管理 / WebDAV 云同步）
 *  2. 个性与布局（外观与显示 / 主页与课表布局）
 *  3. 提醒与系统（本地通知提醒 / 后台保活与诊断）
 *  4. 关于（帮助文档 / 版本信息）
 */
const props = defineProps({
  data: { type: Object, required: true },
  dark: Boolean,
  initialPage: { type: String, default: '' },
})
const emit = defineEmits(['action'])

const page = ref(props.initialPage || '')
const returnPage = ref('')
watch(
  () => props.initialPage,
  (v) => {
    if (!v) return
    returnPage.value = ''
    page.value = v
    emit('action', 'consume-subpage')
  },
  { immediate: true },
)
const versionOpen = ref(false)

function openPage(target) {
  returnPage.value = ''
  page.value = target
}
function closeSubpage() {
  if (returnPage.value) {
    const back = returnPage.value
    returnPage.value = ''
    page.value = back
    return
  }
  page.value = ''
}

const user = computed(() => props.data.user || {})
const card = computed(() => props.data.card || {})
const dav = computed(() => props.data.dav || {})

const initial = computed(() => (user.value.name || '同').slice(-2, -1) || '同')

const account = computed(() => {
  if (user.value.readOnly && user.value.expired) return { text: '登录已失效', cls: 'bad' }
  if (user.value.readOnly) return { text: '未登录', cls: 'muted' }
  if (!user.value.loggedIn) return { text: '未登录', cls: 'muted' }
  return { text: user.value.realName || '已登录', cls: 'ok' }
})
const eduNeedLogin = computed(() => !user.value.loggedIn || !!user.value.readOnly)

const cardStatus = computed(() => {
  if (card.value.bound) return { text: '已登录', cls: 'ok' }
  if (card.value.hasBalance) return { text: '登录已失效', cls: 'bad' }
  return { text: '未登录', cls: 'muted' }
})

const davStatus = computed(() => {
  if (dav.value.busy) return { text: '同步中…', cls: 'muted' }
  if (dav.value.lastAt) return { text: '已同步', cls: 'ok' }
  if (dav.value.configured) return { text: '已配置', cls: 'ok' }
  return { text: '未配置', cls: 'muted' }
})

/** 同步状态里的时间统一到秒：只显示日期没法判断「刚刚更新过没有」。 */
function fullTime(ts) {
  if (!ts) return '暂无更新记录'
  const d = new Date(ts)
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

const updated = computed(() => ({
  edu: fullTime(props.data.lastSync),
  card: fullTime(card.value.at),
  dav: fullTime(dav.value.lastAt),
}))

/** 二级页的动作统一往上抛，App 那一层只知道"要做什么"，不关心是哪个页面发起的。 */
function forward(name, payload) {
  if (name === 'open-auth-log') {
    returnPage.value = page.value
    page.value = 'auth-log'
    return
  }
  emit('action', name, payload)
}

const DETAIL = {
  accounts: AccountsPage,
  dav: DavPage,
  appearance: InterfacePage,
  interface: InterfacePage,
  layout: LayoutPage,
  reminders: RemindersPage,
  system: SystemPage,
  'auth-log': AuthLogPage,
}
const current = computed(() => DETAIL[page.value] || null)

const versionText = computed(() => props.data.version || '—')

/* ---------------- 版本信息 ---------------- */

const REPO = 'https://gitee.com/ashsuperhell/lit_-periscope'

/** 四处数据来源：展示出来，用户能自己核对数据从哪来。 */
const SOURCES = [
  { name: '教务系统', url: 'https://lljw.lit.edu.cn', icon: 'book', tint: 'tint-blue' },
  { name: '校园卡与澡堂水控', url: 'http://ecard.lit.edu.cn', icon: 'wallet', tint: 'tint-teal' },
  { name: '智慧用电', url: 'http://zhyd.sec.lit.edu.cn/zhyd/', icon: 'home', tint: 'tint-amber' },
  { name: '智能查寝', url: 'https://xsfw.sec.lit.edu.cn', icon: 'pin', tint: 'tint-teal' },
]

const update = computed(() => props.data.update || { state: 'idle' })
const checking = computed(() => update.value.state === 'checking')

/**
 * 本地的最短转圈时间。
 *
 * Gitee 有时 200ms 就返回，原生状态从 Checking 跳到 UpToDate，
 * 按钮上的图标还没来得及转就被换掉了 —— 看起来就是"点了没反应"。
 * 这里自己按住 900ms，保证无论网络多快，用户都能看到一次明确的"在检查"。
 */
const localBusy = ref(false)
let localTimer = 0
const busy = computed(() => checking.value || localBusy.value)
function runCheck() {
  if (busy.value) return
  localBusy.value = true
  clearTimeout(localTimer)
  localTimer = setTimeout(() => {
    localBusy.value = false
  }, 900)
  emit('action', 'update')
}
const updateText = computed(() => {
  // 本地转圈期间压住上一次的结果，不然会出现"转着圈却写着已是最新"的矛盾
  if (busy.value) return '正在连接 Gitee…'
  switch (update.value.state) {
    case 'checking':
      return '正在连接 Gitee…'
    case 'latest':
      return '已是最新版本'
    case 'available':
      return `发现新版本 ${update.value.version}`
    case 'failed':
      return update.value.message || '检查更新失败'
    default:
      return ''
  }
})
const updateTone = computed(() => {
  if (update.value.state === 'failed') return 'var(--danger)'
  if (update.value.state === 'available') return 'var(--primary)'
  return 'var(--ink-2)'
})
</script>

<template>
  <!-- 二级页 -->
  <component
    :is="current"
    v-if="current"
    :data="data"
    :dark="dark"
    @close="closeSubpage"
    @action="forward"
  />

  <!-- 一级页 -->
  <div v-else class="wrap stack">
    <div class="group-label">同步状态</div>
    <section class="card raised sync-card m3-seg-list">
      <div class="sync-item m3-seg-item" style="cursor: pointer" @click="openPage('accounts')">
        <div class="row between status-row">
          <span class="lesson-name">教务账户</span>
          <div class="row sync-right">
            <span class="status-line" :class="account.cls">{{ account.text }}</span>
            <button
              v-if="eduNeedLogin"
              v-ripple
              type="button"
              class="btn primary press sync-login-btn"
              @click.stop="$emit('action', 'login')"
            >
              登录
            </button>
          </div>
        </div>
        <div class="cap-3 sync-time">更新于 {{ updated.edu }}</div>
      </div>
      <div class="divider" />
      <div class="sync-item m3-seg-item" style="cursor: pointer" @click="openPage('accounts')">
        <div class="row between status-row">
          <span class="lesson-name">统一身份账户</span>
          <div class="row sync-right">
            <span class="status-line" :class="cardStatus.cls">{{ cardStatus.text }}</span>
            <button
              v-if="!card.bound"
              v-ripple
              type="button"
              class="btn primary press sync-login-btn"
              :disabled="!!card.busy"
              @click.stop="$emit('action', 'card-bind')"
            >
              {{ card.busy ? '登录中…' : '登录' }}
            </button>
          </div>
        </div>
        <div class="cap-3 sync-time">更新于 {{ updated.card }}</div>
      </div>
      <div class="divider" />
      <div class="sync-item m3-seg-item" style="cursor: pointer" @click="openPage('dav')">
        <div class="row between status-row">
          <span class="lesson-name">WebDAV</span>
          <span class="status-line" :class="davStatus.cls">{{ davStatus.text }}</span>
        </div>
        <div class="cap-3 sync-time">更新于 {{ updated.dav }}</div>
      </div>
    </section>

    <div class="group-label">账号与同步</div>
    <section class="card raised seg-section">
      <div class="list m3-seg-list">
        <button v-ripple type="button" class="list-row press m3-seg-item" @click="openPage('accounts')">
          <div class="icon-box inset-sm tint-blue"><Icon name="user" :size="18" /></div>
          <div class="grow">
            <div class="lesson-name">账户管理</div>
            <div class="lesson-meta">教务与统一身份登录 · 自动重登 · 定时刷新</div>
          </div>
          <Icon name="chevron-right" :size="17" style="color: var(--ink-3)" />
        </button>
        <button v-ripple type="button" class="list-row press m3-seg-item" @click="openPage('dav')">
          <div class="icon-box inset-sm tint-teal"><Icon name="download" :size="18" /></div>
          <div class="grow">
            <div class="lesson-name">WebDAV 云同步</div>
            <div class="lesson-meta">课表考试备份 · 偏好与跨设备恢复</div>
          </div>
          <Icon name="chevron-right" :size="17" style="color: var(--ink-3)" />
        </button>
      </div>
    </section>

    <div class="group-label">个性与布局</div>
    <section class="card raised seg-section">
      <div class="list m3-seg-list">
        <button v-ripple type="button" class="list-row press m3-seg-item" @click="openPage('appearance')">
          <div class="icon-box inset-sm tint-violet"><Icon name="sun" :size="18" /></div>
          <div class="grow">
            <div class="lesson-name">外观与显示</div>
            <div class="lesson-meta">M3E / 经典拟态 · 动态取色 · 深色与字号</div>
          </div>
          <Icon name="chevron-right" :size="17" style="color: var(--ink-3)" />
        </button>
        <button v-ripple type="button" class="list-row press m3-seg-item" @click="openPage('layout')">
          <div class="icon-box inset-sm tint-blue"><Icon name="layout" :size="18" /></div>
          <div class="grow">
            <div class="lesson-name">主页与课表布局</div>
            <div class="lesson-meta">概览卡片排序与开关 · 底部导航栏 · 课表视图</div>
          </div>
          <Icon name="chevron-right" :size="17" style="color: var(--ink-3)" />
        </button>
      </div>
    </section>

    <div class="group-label">提醒与系统</div>
    <section class="card raised seg-section">
      <div class="list m3-seg-list">
        <button v-ripple type="button" class="list-row press m3-seg-item" @click="openPage('reminders')">
          <div class="icon-box inset-sm tint-amber"><Icon name="bell" :size="18" /></div>
          <div class="grow">
            <div class="lesson-name">本地通知提醒</div>
            <div class="lesson-meta">课前 15 分钟 · 低电费告警 · 晚间查寝</div>
          </div>
          <Icon name="chevron-right" :size="17" style="color: var(--ink-3)" />
        </button>
        <button v-ripple type="button" class="list-row press m3-seg-item" @click="openPage('system')">
          <div class="icon-box inset-sm tint-teal"><Icon name="shield" :size="18" /></div>
          <div class="grow">
            <div class="lesson-name">后台保活与诊断</div>
            <div class="lesson-meta">保活探针 · 权限自检 · 掉线自测与日志</div>
          </div>
          <Icon name="chevron-right" :size="17" style="color: var(--ink-3)" />
        </button>
      </div>
    </section>

    <div class="group-label">关于</div>
    <section class="card raised seg-section">
      <div class="list m3-seg-list">
        <button v-ripple type="button" class="list-row press m3-seg-item" @click="$emit('action', 'help')">
          <div class="icon-box inset-sm tint-rose"><Icon name="book" :size="18" /></div>
          <div class="grow"><div class="lesson-name">帮助文档</div></div>
          <Icon name="chevron-right" :size="17" style="color: var(--ink-3)" />
        </button>
        <button v-ripple type="button" class="list-row press m3-seg-item" @click="versionOpen = true">
          <div class="icon-box inset-sm tint-slate"><Icon name="info" :size="18" /></div>
          <div class="grow"><div class="lesson-name">版本信息</div></div>
          <span class="cap-3">{{ versionText }}</span>
        </button>
      </div>
    </section>

    <Sheet
      v-if="versionOpen"
      bare
      title="版本信息"
      :subtitle="`洛理 Lite ${versionText}`"
      @close="versionOpen = false"
    >
      <div class="list m3-seg-list">
        <div class="list-row m3-seg-item">
          <div class="icon-box inset-sm tint-slate"><Icon name="info" :size="18" /></div>
          <div class="grow">
            <div class="lesson-name">当前版本</div>
            <div class="lesson-meta">洛阳理工学院 · 非官方客户端</div>
          </div>
          <span class="num" style="font-size: var(--t-lg)">v{{ versionText }}</span>
        </div>
      </div>

      <!-- 手动检查更新的结果就贴在这里：不另弹窗，也不把按钮变灰到看不见 -->
      <div v-if="updateText" class="row" style="padding: 10px 4px 0; gap: 8px">
        <Icon name="refresh" :size="15" :class="{ spin: busy }" :style="{ color: updateTone }" />
        <span class="cap" :style="{ color: updateTone }">{{ updateText }}</span>
        <button
          v-if="update.state === 'available'"
          v-ripple
          type="button"
          class="btn primary press"
          style="padding: 4px 12px; font-size: var(--t-xs)"
          @click="B.openUrl(update.url)"
        >
          下载
        </button>
      </div>

      <div class="group-label">数据来源</div>
      <section class="card raised seg-section">
        <div class="list m3-seg-list">
          <div v-for="s in SOURCES" :key="s.name" class="list-row m3-seg-item" style="align-items: flex-start">
            <div class="icon-box inset-sm" :class="s.tint"><Icon :name="s.icon" :size="18" /></div>
            <div class="grow">
              <div class="lesson-name">{{ s.name }}</div>
              <div class="lesson-meta" style="word-break: break-all">{{ s.url }}</div>
            </div>
          </div>
        </div>
      </section>

      <div class="group-label">开源</div>
      <section class="card raised seg-section">
        <div class="list m3-seg-list">
          <button v-ripple type="button" class="list-row press m3-seg-item" @click="B.openUrl(REPO)">
            <div class="icon-box inset-sm tint-violet"><Icon name="info" :size="18" /></div>
            <div class="grow">
              <div class="lesson-name">项目仓库</div>
              <div class="lesson-meta" style="word-break: break-all">{{ REPO }}</div>
            </div>
            <Icon name="chevron-right" :size="17" style="color: var(--ink-3)" />
          </button>
        </div>
      </section>

      <template #foot>
        <span class="grow" />
        <button v-ripple type="button" class="btn primary" :disabled="busy" @click="runCheck">
          <Icon name="refresh" :size="16" :class="{ spin: busy }" />
          {{ busy ? '正在检查…' : '检查更新' }}
        </button>
      </template>
    </Sheet>
  </div>
</template>

<style scoped>
.sync-right {
  gap: 8px;
}

.sync-login-btn {
  height: 28px;
  padding: 0 12px;
  font-size: var(--t-xs);
  border-radius: 999px;
}
</style>
