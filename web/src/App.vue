<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, provide, ref, watch } from 'vue'
import Dock from './components/Dock.vue'
import Icon from './components/Icon.vue'
import Overview from './screens/Overview.vue'
import Schedule from './screens/Schedule.vue'
import Grades from './screens/Grades.vue'
import Exam from './screens/Exam.vue'
import Settings from './screens/Settings.vue'
import Help from './screens/Help.vue'
import { buildMock } from './lib/mock'
import { tabIcon } from './lib/nav'
import { runBack } from './lib/backstack'
import * as B from './lib/bridge'
import { useClock } from './lib/clock'
import { courseTone, hhmm, minutes } from './lib/format'
import { SCROLL } from './lib/head'
import { useKeyboard } from './lib/keyboard'

/** 原生没给排布时的兜底（旧版桥、浏览器预览首帧）。与 NavLayout.Default 一致。 */
const DEFAULT_NAV = [
  { id: 'overview', label: '概览', visible: true, canHide: true },
  { id: 'schedule', label: '课表', visible: true, canHide: true },
  { id: 'exam', label: '考试', visible: true, canHide: true },
  { id: 'grades', label: '成绩', visible: true, canHide: true },
  { id: 'settings', label: '设置', visible: true, canHide: false },
]

/** 原生没给概览排布时的兜底。与 OverviewLayout.Default 一致。 */
const DEFAULT_OVERVIEW = [
  { id: 'timeline', label: '课程状态', visible: true, canHide: true },
  { id: 'card', label: '校园卡余额', visible: true, canHide: true },
  { id: 'exams', label: '考试倒计时', visible: true, canHide: true },
  { id: 'semester', label: '学期进度', visible: true, canHide: true },
  { id: 'week', label: '这一周', visible: true, canHide: true },
  { id: 'grades', label: '寝室电费', visible: true, canHide: true },
]

const SCREENS = { overview: Overview, schedule: Schedule, exam: Exam, grades: Grades, settings: Settings }

const route = ref('overview')
/** .content 的滚动位置：页头吸顶后按它折叠（见 lib/head.js）。 */
const scrollY = ref(0)
provide(SCROLL, scrollY)
/** 输入法在前台时 dock 要让位（见 lib/keyboard.js）。 */
const kbdOpen = useKeyboard()
const data = ref(null)
const tip = ref('')
const helpOpen = ref(false)
let tipTimer = 0
let probeTimer = 0
const bootError = ref('')

const screen = computed(() => SCREENS[route.value] || Overview)
const dark = computed(() => !!data.value?.dark)

/* ---------------- 伪装状态栏（五个页面共用） ---------------- */

const { time: clockTime } = useClock({ every: 1000 })

const clock = computed(() => hhmm(clockTime.value.getHours() * 60 + clockTime.value.getMinutes()))
const nowMin = computed(() => clockTime.value.getHours() * 60 + clockTime.value.getMinutes())

/** 概览之外有左上角大标题：状态栏左侧就显示页名，不再重复时间与课数。 */
const pageTitle = computed(() => tabs.value.find((t) => t.id === route.value)?.label || '')

const todayLessons = computed(() =>
  [...(data.value?.todayLessons || [])].sort((a, b) => minutes(a.startTime) - minutes(b.startTime)),
)
const running = computed(
  () =>
    todayLessons.value.find(
      (l) => nowMin.value >= minutes(l.startTime) && nowMin.value < minutes(l.endTime),
    ) || null,
)
const accent = computed(() =>
  running.value ? `var(--c${courseTone(running.value.course)})` : 'var(--ink-3)',
)
const todayCount = computed(
  () => Number(data.value?.stats?.todayCount ?? todayLessons.value.length) || 0,
)

const OFFLINE = '#C3C8D4'
const BAD = '#E5484D'
/** 三个灯：教务 / 统一身份 / WebDAV。和原来概览页头同一套口径。 */
const lights = computed(() => {
  const u = data.value?.user || {}
  const c = data.value?.card || {}
  const d = data.value?.dav || {}
  return [
    { key: 'edu', color: u.readOnly && u.expired ? BAD : u.readOnly ? OFFLINE : '#2E7CF6' },
    { key: 'card', color: c.bound ? '#34B27B' : c.hasBalance ? BAD : OFFLINE },
    { key: 'dav', color: d.busy ? '#F0A521' : d.configured ? '#F0A521' : OFFLINE, pulse: !!d.busy },
  ]
})

/**
 * 底栏来自原生快照里的排布，不写死五个 tab。
 *
 * 用户能在设置里改顺序、藏页面；两套界面若各读各的，改完顺序只有一边生效。
 */
const navList = computed(() => (data.value?.nav?.length ? data.value.nav : DEFAULT_NAV))
const tabs = computed(() =>
  navList.value.filter((t) => t.visible).map((t) => ({ id: t.id, label: t.label, icon: tabIcon(t.id) })),
)

/** dock 那枚磨砂小片停在哪个格子。现在只按"当前页"给整数，切换时靠 CSS 过渡滑过去。 */
const dockIndex = computed(() => Math.max(0, tabs.value.findIndex((t) => t.id === route.value)))

/**
 * 主题与字号落在 <html> 上，不落在组件根节点：
 * 拟态的底色要盖住整屏（含底部安全区），任何一层容器有自己的背景都会在边缘露出接缝。
 */
function syncChrome() {
  const root = document.documentElement
  root.dataset.theme = dark.value ? 'dark' : 'light'
  root.style.setProperty('--scale', String(data.value?.fontScale || 1))
  // 只保证系统栏底色一致，避免切换瞬间闪白；图标明暗由原生用 WindowInsetsController 设
  document
    .querySelector('meta[name="theme-color"]')
    ?.setAttribute('content', dark.value ? '#24262C' : '#E7EAF1')
}

/** 乐观更新：先在本地生效，再让原生落盘。跨桥往返要一帧，等回来才动会显得粘手。 */
function patch(next) {
  data.value = { ...(data.value || {}), ...next }
  syncChrome()
}

function flash(text) {
  tip.value = text
  clearTimeout(tipTimer)
  tipTimer = setTimeout(() => (tip.value = ''), 2200)
}

/* ---------------- 预览模式下的本地改动 ---------------- */

/** 浏览器里没有原生：把考试改在本地数组上，好让表单与列表能真的测出来。 */
function previewSaveExam(draft) {
  const list = [...(data.value?.exams || [])]
  const id = draft.id || `local-${Date.now()}`
  const entry = {
    date: draft.date,
    startTime: draft.start,
    endTime: draft.end,
    course: draft.course,
    place: draft.place || '待定',
    seat: draft.seat ? `座位 ${draft.seat}` : '',
    note: draft.note,
    id,
    manual: true,
  }
  const i = list.findIndex((e) => e.id === id)
  if (i >= 0) list[i] = entry
  else list.push(entry)
  patch({ exams: list })
  flash(draft.id ? '已保存修改（仅预览）' : '已添加考试（仅预览）')
}

function previewDeleteExam(id) {
  patch({ exams: (data.value?.exams || []).filter((e) => e.id !== id) })
  flash('已删除（仅预览）')
}

/** 预览模式下改排布，让排序按钮当场有反馈。 */
function previewNavMove({ id, up }) {
  const list = [...navList.value]
  const from = list.findIndex((t) => t.id === id)
  const to = up ? from - 1 : from + 1
  if (from < 0 || to < 0 || to >= list.length) return
  ;[list[from], list[to]] = [list[to], list[from]]
  patch({ nav: list })
}

function previewNavVisible({ id, visible }) {
  patch({ nav: navList.value.map((t) => (t.id === id ? { ...t, visible } : t)) })
}

const overviewList = computed(() => (data.value?.overview?.length ? data.value.overview : DEFAULT_OVERVIEW))

function previewOverviewMove({ id, up }) {
  const list = [...overviewList.value]
  const from = list.findIndex((t) => t.id === id)
  const to = up ? from - 1 : from + 1
  if (from < 0 || to < 0 || to >= list.length) return
  ;[list[from], list[to]] = [list[to], list[from]]
  patch({ overview: list })
}

function previewOverviewVisible({ id, visible }) {
  patch({ overview: overviewList.value.map((t) => (t.id === id ? { ...t, visible } : t)) })
}

/** 预览模式下改 WebDAV 表单：只在本地生效，不发请求。 */
function patchDav(next) {
  patch({ dav: { ...(data.value?.dav || {}), ...next } })
}

/** 定时刷新只有两组，scope 决定改哪一组。 */
function patchAutoRefresh(scope, next) {
  const key = scope === 'card' ? 'cardRefresh' : 'eduRefresh'
  patch({ [key]: { ...(data.value?.[key] || {}), ...next } })
}

/* ---------------- 动作 ---------------- */

function onAction(name, payload) {
  switch (name) {
    case 'toggle-dark': {
      const next = !dark.value
      patch({ dark: next })
      if (B.isNative()) B.setDark(next)
      else flash(next ? '深色模式（仅预览）' : '亮色模式（仅预览）')
      break
    }
    case 'theme-mode': {
      const mode = payload
      const systemDark =
        typeof window !== 'undefined' && window.matchMedia
          ? window.matchMedia('(prefers-color-scheme: dark)').matches
          : false
      const nextDark = mode === 'Dark' || (mode === 'System' && systemDark)
      patch({ themeMode: mode, dark: nextDark })
      if (B.isNative()) B.setThemeMode(mode)
      break
    }
    case 'auto-refresh': {
      const scope = payload?.scope === 'card' ? 'card' : 'edu'
      const on = !!payload?.on
      patchAutoRefresh(scope, { enabled: on })
      if (B.isNative()) B.setAutoRefresh(scope, on)
      else flash(on ? '定时刷新已开（仅预览）' : '定时刷新已关（仅预览）')
      break
    }
    case 'auto-refresh-minutes': {
      const scope = payload?.scope === 'card' ? 'card' : 'edu'
      const minutes = Number(payload?.minutes) || 60
      patchAutoRefresh(scope, { minutes })
      if (B.isNative()) B.setAutoRefreshMinutes(scope, minutes)
      break
    }
    case 'week-jump': {
      if (!tabs.value.some((t) => t.id === 'schedule')) {
        flash('课表页已隐藏')
        break
      }
      route.value = 'schedule'
      if (B.isNative()) B.jumpWeek(payload)
      else patch({ weekIndex: Number(payload) || 0 })
      break
    }
    case 'font': {
      const scales = { Normal: 1, Large: 1.15, Larger: 1.3 }
      patch({ fontScaleName: payload, fontScale: scales[payload] || 1.15 })
      if (B.isNative()) B.setFontScale(payload)
      break
    }
    case 'refresh':
      doRefresh()
      break
    case 'login':
      if (B.isNative()) B.openLogin()
      else flash('登录只在 App 内可用')
      break
    case 'logout':
      if (B.isNative()) B.logout()
      else flash('退出登录只在 App 内可用')
      break
    case 'help':
      helpOpen.value = true
      break
    case 'update':
      if (B.isNative()) B.checkUpdate()
      else flash('当前已是最新版本')
      break
    case 'week':
      if (B.isNative()) B.stepWeek(payload)
      else flash(`第 ${(data.value?.week?.no || 0) + payload} 周（仅预览）`)
      break
    case 'tab':
      route.value = payload
      break
    case 'exam-term':
      if (B.isNative()) B.setExamTerm(payload)
      else patch({ examTerm: payload })
      break
    case 'exam-save':
      if (B.isNative()) B.saveExam(payload)
      else previewSaveExam(payload)
      break
    case 'exam-delete':
      if (B.isNative()) B.deleteExam(payload)
      else previewDeleteExam(payload)
      break
    case 'nav-move':
      if (B.isNative()) B.moveTab(payload.id, payload.up)
      else previewNavMove(payload)
      break
    case 'nav-visible':
      if (B.isNative()) B.setTabVisible(payload.id, payload.visible)
      else previewNavVisible(payload)
      break
    case 'nav-reset':
      if (B.isNative()) B.resetNav()
      else patch({ nav: DEFAULT_NAV })
      break
    case 'overview-move':
      if (B.isNative()) B.moveOverview(payload.id, payload.up)
      else previewOverviewMove(payload)
      break
    case 'overview-visible':
      if (B.isNative()) B.setOverviewVisible(payload.id, payload.visible)
      else previewOverviewVisible(payload)
      break
    case 'overview-reset':
      if (B.isNative()) B.resetOverview()
      else patch({ overview: DEFAULT_OVERVIEW })
      break
    case 'name-mode': {
      const u = data.value?.user || {}
      patch({ user: { ...u, nameMode: payload } })
      if (B.isNative()) B.setNameMode(payload)
      break
    }
    case 'nickname': {
      const u = data.value?.user || {}
      patch({ user: { ...u, nickname: payload } })
      if (B.isNative()) B.setNickname(payload)
      break
    }
    case 'haptics': {
      const u = data.value?.user || {}
      patch({ user: { ...u, haptics: !!payload } })
      if (B.isNative()) B.setHaptics(!!payload)
      else flash(payload ? '震动反馈已开（仅预览）' : '震动反馈已关（仅预览）')
      break
    }
    case 'card-bind':
      if (B.isNative()) B.bindCard()
      else flash('校园卡绑定只在 App 内可用')
      break
    case 'card-refresh':
      if (B.isNative()) B.refreshCard()
      else flash('刷新余额只在 App 内可用')
      break
    case 'card-unbind':
      if (B.isNative()) B.unbindCard()
      else flash('解绑只在 App 内可用')
      break
    case 'card-auto-save':
      if (B.isNative()) B.saveCardAuto(payload?.account || '', payload?.password || '')
      else flash('自动登录只在 App 内可用')
      break
    case 'card-auto-off':
      if (B.isNative()) B.clearCardAuto()
      else flash('自动登录只在 App 内可用')
      break
    case 'card-auto-code':
      if (B.isNative()) B.submitCardAutoCode(payload?.code || '')
      else flash('动态验证码只在 App 内可用')
      break
    case 'card-auto-code-cancel':
      if (B.isNative()) B.cancelCardAutoCode()
      break
    case 'edu-auto-save':
      if (B.isNative()) B.saveEduAuto(payload?.account || '', payload?.password || '')
      else flash('教务自动登录只在 App 内可用')
      break
    case 'edu-auto-off':
      if (B.isNative()) B.clearEduAuto()
      else flash('教务自动登录只在 App 内可用')
      break
    case 'dav-preset':
      if (B.isNative()) B.applyDavPreset(payload)
      else patchDav({ server: 'https://dav.jianguoyun.com/dav', directory: '/luolit' })
      break
    case 'dav-server':
      if (B.isNative()) B.setDavServer(payload)
      else patchDav({ server: payload })
      break
    case 'dav-directory':
      if (B.isNative()) B.setDavDirectory(payload)
      else patchDav({ directory: payload })
      break
    case 'dav-user':
      if (B.isNative()) B.setDavUser(payload)
      else patchDav({ user: payload })
      break
    case 'dav-password':
      if (B.isNative()) B.setDavPassword(payload)
      else patchDav({ hasPassword: !!payload })
      break
    case 'dav-auto-upload':
      if (B.isNative()) B.setDavAutoUpload(payload)
      else patchDav({ autoUpload: payload })
      break
    case 'dav-auto-download':
      if (B.isNative()) B.setDavAutoDownload(payload)
      else patchDav({ autoDownload: payload })
      break
    case 'dav-test':
      if (B.isNative()) B.testDav()
      else flash('连接测试只在 App 内可用')
      break
    case 'dav-upload':
      if (B.isNative()) B.davUpload()
      else flash('上传只在 App 内可用')
      break
    case 'dav-download':
      if (B.isNative()) B.davDownload()
      else flash('下载只在 App 内可用')
      break
    case 'dav-confirm':
      if (B.isNative()) B.davConfirmImport()
      else flash('导入只在 App 内可用')
      break
    case 'dav-cancel':
      if (B.isNative()) B.davCancelImport()
      else patchDav({ pendingImport: null })
      break
    case 'dav-dismiss':
      if (B.isNative()) B.dismissDavMessage()
      else patchDav({ message: null })
      break
    default:
      break
  }
}

/* ---------------- 下拉刷新 ---------------- */

const contentEl = ref(null)
const pull = ref(0)
const armed = ref(false)

let startX = 0
let startY = 0
let pullActive = false
let axis = ''

/**
 * 从触点往上找，碰到第一个“overflowY 是 auto/scroll 且内容超高”的容器就返回它。
 *
 * 横屏课表是嵌套滚动：外层 .content 不滚（整页一屏），里层 .week-scroll 滚。
 * 不做这一步，下拉刷新的手势会把里层的滚动整个吃掉 —— 表现就是
 * “横屏上课表拖不动”。竖屏没有嵌套滚动，这个函数直接返回 null，行为不变。
 */
function innerScroller(node) {
  let n = node
  while (n && n !== contentEl.value) {
    if (n.scrollHeight > n.clientHeight + 1) {
      const oy = getComputedStyle(n).overflowY
      if (oy === 'auto' || oy === 'scroll') return n
    }
    n = n.parentElement
  }
  return null
}


/** 触发刷新要拉到的距离，和胶囊完全露出的高度。 */
const PULL_TRIGGER = 78
const PULL_MAX = 132

const refreshing = computed(() => !!data.value?.refresh?.busy)
/** 手指还按着、已经有了下拉位移：此时轮廓条跟着进度长出来。 */
const pulling = computed(() => pull.value > 0 && !refreshing.value)
const pullProgress = computed(() => Math.min(1, pull.value / PULL_TRIGGER))
/** 三盏灯按进度依次点亮，拉满时说明松手就会刷。 */
const litCount = computed(() => Math.ceil(pullProgress.value * 3))
const pullLabel = computed(() => (armed.value ? '松开刷新' : '下拉刷新'))
/**
 * 下拉阶段的轮廓弧：一段短弧，转动**只由手指位移驱动**。
 *
 * - 按住不动就不转，不会自己空转；
 * - 全程约 1.4 圈，超过一圈后无缝接上，所以不会停在某个"尽头"。
 */
const RING_ARC = 16
const ringPull = computed(() => ({
  strokeDasharray: `${RING_ARC} ${100 - RING_ARC}`,
  strokeDashoffset: `${(-(pull.value / PULL_MAX) * 140).toFixed(1)}`,
}))
/** 原生那边刷新结束后会给一个 mark：Ok / Warn / Notice，1.8s 或 4s 后自己清回 None。 */
const mark = computed(() => data.value?.refresh?.mark || 'None')
const reason = computed(() => data.value?.refresh?.reason || '')
/** 上一次的结论已经作废：这次下拉讲的是进度，不该把旧结论重新长出来。 */
const stale = ref(false)

/**
 * 刷新结果只在状态栏右侧那颗胶囊里说，不再另挂一枚下拉胶囊。
 *
 * 刷新的过程是「外圈转、三盏灯依次亮」，结束后胶囊横向展开成一句话；
 * mark 被原生清回 None 后，文字自己缩回去。
 */
const resultText = computed(() => {
  if (refreshing.value) return ''
  switch (mark.value) {
    case 'Ok':
      return '已更新'
    case 'Warn':
      return reason.value || '刷新失败'
    case 'Notice':
      return reason.value || '未登录'
    default:
      return ''
  }
})
const resultVisible = computed(() => !refreshing.value && !stale.value && !!resultText.value)
const statusState = computed(() => {
  if (refreshing.value) return 'busy'
  if (!resultVisible.value) return 'idle'
  if (mark.value === 'Ok') return 'ok'
  return mark.value === 'Notice' ? 'notice' : 'warn'
})

function doRefresh() {
  if (B.isNative()) {
    B.refresh()
  } else {
    flash('正在刷新…（浏览器预览无数据源）')
  }
}

/*
 * 手势必须手写绑定，不能用模板上的 @touchmove.passive：
 *
 * ① 只有非 passive 才能 preventDefault。顶部下拉时如果放行，WebView 会同时做
 *    原生 overscroll 回弹，页面跟着动、胶囊也在动 —— 两套位移叠在一起，看着就是"不跟手"。
 * ② 方向锁要在拿到前几个 move 后再定：一上来就把竖直判定写死，会把课表那种
 *    横向滑动吃掉。
 */
function onTouchStart(e) {
  // 一开拉就作废旧结论：否则上一次的「刷新失败」会被当成本次下拉的反馈又长出来
  if (stale.value === false && mark.value !== 'None') stale.value = true
  /*
   * 一进门先无条件清状态。
   *
   * 这是上一版"页面滑不动"的根因：下面的守卫条件直接 return 时没有复位 pullActive，
   * 只要上一次手势因为任何原因没走到 touchend（换页把容器换掉了、WebView 吞了事件、
   * 手指滑出内容区……），pullActive 就一直是 true、startY 一直停在旧值。
   * 之后每一次 touchmove 都拿新手指位置减旧 startY，dy 恒为正 —— 于是每一帧都
   * preventDefault，整个页面被 JS 按住，滚不动。清状态必须放在所有 return 之前。
   */
  pullActive = false
  pull.value = 0
  armed.value = false
  axis = ''

  const el = contentEl.value
  // 只在顶部、单指时接管，否则会跟课表那类横向滚动抢手势
  if (!el || el.scrollTop > 0 || e.touches.length !== 1 || refreshing.value) return
  /*
   * 手指落在内层滚动容器上（横屏课表的整周网格）就整段放手，让浏览器自己滚。
   *
   * 不能再「先接管、方向判定时再还给它」：外层这个 touchmove 是 non-passive，
   * 旧版 WebView 只要在其中任何一帧 preventDefault，这一段手势的原生滚动就再也
   * 起不来 —— 表现正是「横屏课表拖不动」。代价是内层顶上不能下拉刷新，可以接受。
   */
  if (innerScroller(e.target)) return
  const t = e.touches[0]
  startX = t.clientX
  startY = t.clientY
  pullActive = true
}

function onTouchMove(e) {
  if (!pullActive) return
  const el = contentEl.value
  if (!el) return
  const t = e.touches[0]
  const dy = t.clientY - startY
  const dx = t.clientX - startX

  /*
   * 方向锁：一旦判定不是"往下拉"，立刻彻底放手。
   *
   * 不能只 return 而不清 pullActive —— 那样这一次手势里每一帧都还会进来算 dy，
   * 只要手指落点比起点低就 dy > 0，又去 preventDefault，把原生滚动按住不动。
   * 代价是这一根手指剩下的行程不再可能触发下拉，但下拉本来就该在起手那一两帧定生死。
   */
  if (!axis) {
    if (Math.abs(dy) < 6 && Math.abs(dx) < 8) return
    if (Math.abs(dx) >= Math.abs(dy)) {
      pullActive = false
      return
    }
    if (dy <= 0) {
      pullActive = false
      return
    }
    axis = 'y'
  }

  if (el.scrollTop > 0) {
    pullActive = false
    pull.value = 0
    armed.value = false
    return
  }

  /*
   * 上推：位移跟着手指退回去，退到起点就取消。
   *
   * 这一帧仍然要 preventDefault：手势已经被接管，放行会让 WebView 接着做原生
   * overscroll，页面和轮廓条两套位移叠在一起。手指没松开之前都算同一次下拉。
   */
  if (dy <= 0) {
    pull.value = 0
    armed.value = false
    if (e.cancelable) e.preventDefault()
    return
  }

  // 阻尼 0.62：手指 100px 只走 62px。压低灵敏度，手滑一下不会立刻触发刷新。
  const d = Math.min(PULL_MAX, dy * 0.62)
  pull.value = d
  armed.value = d >= PULL_TRIGGER
  // 接管这一次 move，别让 WebView 再叠一层原生回弹
  if (e.cancelable) e.preventDefault()
}

function onTouchEnd() {
  if (!pullActive) return
  pullActive = false
  const go = armed.value
  // 松手后交给状态栏：下一次原生推送会把 busy 点亮
  pull.value = 0
  armed.value = false
  if (go && !refreshing.value) doRefresh()
}

/** 生命周期里挂/摘：非 passive 的 touchmove 只能在 addEventListener 上给。
 *  先摘再挂，保证同一个元素上永远只有一份监听（重复绑会让每次 move 跑两遍）。 */
function bindPull() {
  const el = contentEl.value
  if (!el) return
  unbindPull()
  el.addEventListener('touchstart', onTouchStart, { passive: true })
  el.addEventListener('touchmove', onTouchMove, { passive: false })
  el.addEventListener('touchend', onTouchEnd, { passive: true })
  el.addEventListener('touchcancel', onTouchEnd, { passive: true })
  el.addEventListener('scroll', onScroll, { passive: true })
}
function unbindPull() {
  const el = contentEl.value
  if (!el) return
  el.removeEventListener('touchstart', onTouchStart)
  el.removeEventListener('touchmove', onTouchMove)
  el.removeEventListener('touchend', onTouchEnd)
  el.removeEventListener('touchcancel', onTouchEnd)
  el.removeEventListener('scroll', onScroll)
}

/** 页头折叠读的就是这个值；换页归零时它也会跟着归零（滚动事件会触发）。 */
function onScroll() {
  scrollY.value = contentEl.value?.scrollTop || 0
}

/**
 * 系统返回键先问 Web：打开了帮助页/表单就关掉，停在二级页面就回概览，在概览才让 App 退出。
 * 原生通过 evaluateJavascript 调它，返回 "true" 表示已消费。
 */
window.__neoDebug = () => ({
  hasData: !!data.value,
  route: route.value,
  help: helpOpen.value,
  bootError: bootError.value,
  theme: document.documentElement.dataset.theme,
  appH: document.querySelector('.app')?.getBoundingClientRect().height ?? -1,
  contentH: document.querySelector('.content')?.getBoundingClientRect().height ?? -1,
  contentScroll: document.querySelector('.content')?.scrollHeight ?? -1,
  kids: document.querySelector('.content')?.children.length ?? -1,
  text: (document.querySelector('.content')?.innerText || '').slice(0, 60),
})

window.__neoBack = () => {
  // 先关最上面一层覆盖（帮助页、考试表单）
  if (runBack()) return true
  if (route.value !== 'overview') {
    route.value = 'overview'
    return true
  }
  return false
}

function onTab() {
  if (B.isNative()) B.haptic('tap')
}

/*
 * 换页回到顶部：滚动容器是公用的，不归零的话切到新课表会停在上一页的位置。
 *
 * 必须等 DOM 换完再归零：Chrome 的滚动锚定会在新内容布局后「帮你」把位置补回去，
 * 提前设 0 会被它覆盖（表现就是切了页还停在半截）。
 */
watch(route, () => {
  // 连打三枪：换页时浏览器/焦点恢复会在布局之后再塞一个 scrollTop 回来，
  // 只在 nextTick 归零有时会被它盖掉
  const zero = () => {
    const el = contentEl.value
    if (el) el.scrollTop = 0
  }
  nextTick(zero)
  setTimeout(zero, 60)
  setTimeout(zero, 180)
})

/*
 * 换页时 `:key="route"` 会把整个 .content 换成一个新元素 —— 旧元素连同它身上的
 * 监听一起消失。跟着 ref 走，ref 一换就重挂，比在 watch(route) 里赌 nextTick 稳。
 */
watch(contentEl, (el) => {
  if (el) bindPull()
})

watch(
  () => data.value?.toast,
  (v) => {
    if (!v) return
    flash(v)
    // 原生那边的 toast 是一次性的：消费掉，否则下一次任意状态推送会把它再弹一遍
    if (B.isNative()) B.consumeToast()
  },
)

// 原生把"藏掉当前页"的排布推过来了：切到第一个还可见的页面，别让整屏空白
watch(
  () => tabs.value.map((t) => t.id).join(','),
  () => {
    if (!tabs.value.some((t) => t.id === route.value)) route.value = tabs.value[0]?.id || 'overview'
  },
)

/*
 * 刷新结果就在胶囊里说：对号 / 锁 / 黄三角 + 一句原因。
 * 停留时长由原生控制（对号 1.8s、带原因 4s），mark 清回 None 后胶囊自己缩回去，
 * 所以这里只负责在一份新结果到来时把「作废」标记清掉。
 */
watch(mark, (v) => {
  if (v !== 'None') stale.value = false
})

watch(refreshing, (v) => {
  if (v) stale.value = false
})

/**
 * 跨零点。
 *
 * 「今天有几节课」「下次上课是哪天」都是原生在生成快照时按当天算出来的，
 * 页面挂在那儿不动就不会有新快照 —— 23:59 打开、00:01 再看，整页还是昨天的。
 * 日期一变就重读一次快照（`state()` 每次都重新算 today，不必真的联网刷新）。
 */
let dayTimer = 0
function localDay() {
  const d = new Date()
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}
function checkDay() {
  const today = data.value?.today?.date
  if (!today || today === localDay()) return
  const fresh = B.isNative() ? B.readState() : null
  if (fresh) {
    data.value = fresh
    syncChrome()
  }
}
function onVisibleDay() {
  if (!document.hidden) checkDay()
}

onMounted(() => {
  bindPull()
  dayTimer = window.setInterval(checkDay, 30000)
  document.addEventListener('visibilitychange', onVisibleDay)
  try {
    // 先注册再取初值：反过来的话，启动那一下的推送会丢
    B.onState((next) => {
      data.value = next
      syncChrome()
    })

    const initial = B.readState()
    if (initial) {
      data.value = initial
      syncChrome()
      return
    }

    data.value = buildMock()
    syncChrome()

    // WebView 注入 bridge 的时机理论上早于页面脚本，但旧版 WebView 偶尔晚几帧。
    // 补几次探测，拿到真数据就停，别让假数据一直挂着。
    let tries = 0
    probeTimer = setInterval(() => {
      const late = B.readState()
      if (late) {
        data.value = late
        syncChrome()
        clearInterval(probeTimer)
      } else if (++tries > 6) {
        clearInterval(probeTimer)
      }
    }, 150)
  } catch (e) {
    // 白屏时把原因摆在屏幕上：连不上 DevTools 的机器上，这是唯一的现场
    bootError.value = `启动失败：${(e && (e.stack || e.message)) || e}`
    console.error(e)
  }
})

// 生命周期钩子必须在 setup 期间注册；放进 onMounted 回调里 Vue 会警告无效
onBeforeUnmount(() => {
  unbindPull()
  clearInterval(probeTimer)
  clearInterval(dayTimer)
  clearTimeout(tipTimer)
  document.removeEventListener('visibilitychange', onVisibleDay)
})
</script>

<template>
  <div class="app" :class="{ 'kbd-open': kbdOpen }">
    <!--
      伪装状态栏：五个页面始终显示。
      概览页左侧是「时间 | 今日课数 · 在上课/空闲」，其余页面换成左上角大标题；
      右侧三盏灯胶囊同时承担刷新反馈：刷新时外圈转动、三灯依次闪烁，结束后展开一句结论。
    -->
    <header class="statusbar">
      <div class="sb-left">
        <template v-if="route === 'overview'">
          <span class="ov-clock tabular">{{ clock }}</span>
          <span class="ov-sep" />
          <span class="ov-count" :class="{ free: !todayCount }">{{ todayCount || 'F' }}</span>
          <span class="ov-now" :style="{ color: accent }">
            <Icon :name="running ? 'study' : 'coffee'" :size="19" />
          </span>
        </template>
        <span v-else class="sb-title">{{ pageTitle }}</span>
      </div>

      <span
        class="sb-pill raised-sm"
        :class="[statusState, { pulling, armed: pulling && armed }]"
        role="status"
        :aria-label="pulling ? pullLabel : resultVisible ? resultText : '账户状态'"
      >
        <svg v-if="refreshing || pulling" class="sb-ring" :class="{ pull: pulling }" aria-hidden="true">
          <rect
            x="0"
            y="0"
            width="100%"
            height="100%"
            rx="16"
            ry="16"
            pathLength="100"
            :style="pulling ? ringPull : null"
          />
        </svg>
        <span class="sb-dots">
          <i
            v-for="(l, i) in lights"
            :key="l.key"
            :class="{ pulse: l.pulse && !refreshing, lit: pulling && i < litCount }"
            :style="{ background: l.color, '--dot': l.color }"
          />
        </span>
        <span class="sb-text" :class="{ show: resultVisible || (pulling && armed) }">
          {{ pulling ? (armed ? '松开刷新' : '') : resultText }}
        </span>
      </span>
    </header>

    <!--
      :key="route" 换掉整个滚动容器：同一块 .content 复用时，浏览器会把上一页的
      scrollTop 原样带过来（滚动锚定关掉也没用，那是另一套恢复机制），
      表现就是切页后停在半截。换容器比事后归零可靠。
    -->
    <main :key="route" ref="contentEl" class="content">
      <div v-if="!data" class="wrap">
        <div class="empty" style="padding-top: 120px">{{ bootError || '正在载入…' }}</div>
      </div>
      <component v-else :is="screen" :key="route" :data="data" :dark="dark" class="rise" @action="onAction" />
    </main>

    <transition name="tip">
      <div v-if="tip" class="toast raised-sm">{{ tip }}</div>
    </transition>

    <!-- 帮助页自己带进出动画（内部 Teleport 到 body，包 transition 会失去单一根节点） -->
    <Help v-if="helpOpen" :data="data || {}" @close="helpOpen = false" />

    <Dock v-model="route" :tabs="tabs" :progress="dockIndex" @tap="onTab" />
  </div>
</template>
