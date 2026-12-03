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
import { buildMock, resolveMockPalette } from './lib/mock'
import { tabIcon } from './lib/nav'
import { runBack } from './lib/backstack'
import * as B from './lib/bridge'
import { useClock } from './lib/clock'
import { courseTone, hhmm, minutes } from './lib/format'
import { SCROLL } from './lib/head'
import { useKeyboard } from './lib/keyboard'

const DEFAULT_NAV = [
  { id: 'overview', label: '概览', visible: true, canHide: true },
  { id: 'schedule', label: '课表', visible: true, canHide: true },
  { id: 'exam', label: '考试', visible: true, canHide: true },
  { id: 'grades', label: '成绩', visible: true, canHide: true },
  { id: 'settings', label: '设置', visible: true, canHide: false },
]

const DEFAULT_OVERVIEW = [
  { id: 'timeline', label: '课程状态', visible: true, canHide: true },
  { id: 'card', label: '校园卡余额', visible: true, canHide: true },
  { id: 'grades', label: '寝室电费', visible: true, canHide: true },
  { id: 'bath', label: '澡堂用水码', visible: true, canHide: true },
  { id: 'checkin', label: '智能查寝', visible: true, canHide: true },
  { id: 'exams', label: '考试倒计时', visible: true, canHide: true },
  { id: 'semester', label: '学期进度', visible: true, canHide: true },
  { id: 'week', label: '这一周', visible: true, canHide: true },
]

const PALETTE_CSS_MAP = {
  bg: '--md-bg',
  surface: '--md-surface',
  surfaceLow: '--md-surface-low',
  surfaceHigh: '--md-surface-high',
  surfaceHighest: '--md-surface-highest',
  onSurface: '--md-on-surface',
  onSurfaceVariant: '--md-on-surface-variant',
  primary: '--md-primary',
  onPrimary: '--md-on-primary',
  primaryContainer: '--md-primary-container',
  onPrimaryContainer: '--md-on-primary-container',
  secondary: '--md-secondary',
  onSecondary: '--md-on-secondary',
  secondaryContainer: '--md-secondary-container',
  onSecondaryContainer: '--md-on-secondary-container',
  tertiary: '--md-tertiary',
  onTertiary: '--md-on-tertiary',
  tertiaryContainer: '--md-tertiary-container',
  onTertiaryContainer: '--md-on-tertiary-container',
  error: '--md-error',
  onError: '--md-on-error',
  errorContainer: '--md-error-container',
  onErrorContainer: '--md-on-error-container',
  outline: '--md-outline',
  outlineVariant: '--md-outline-variant',
  c1: '--md-c1',
  c2: '--md-c2',
  c3: '--md-c3',
  c4: '--md-c4',
  c5: '--md-c5',
  c6: '--md-c6',
  c1Bg: '--md-c1-bg',
  c2Bg: '--md-c2-bg',
  c3Bg: '--md-c3-bg',
  c4Bg: '--md-c4-bg',
  c5Bg: '--md-c5-bg',
  c6Bg: '--md-c6-bg',
  c1Fg: '--md-c1-fg',
  c2Fg: '--md-c2-fg',
  c3Fg: '--md-c3-fg',
  c4Fg: '--md-c4-fg',
  c5Fg: '--md-c5-fg',
  c6Fg: '--md-c6-fg',
}

const SCREENS = { overview: Overview, schedule: Schedule, exam: Exam, grades: Grades, settings: Settings }

const route = ref('overview')
const scrollY = ref(0)
provide(SCROLL, scrollY)
const kbdOpen = useKeyboard()
const data = ref(null)
const tip = ref('')
const helpOpen = ref(false)
const examPrefill = ref(null)
const settingsSubpage = ref('')
const checkinOpenHint = ref(0)
let tipTimer = 0
let probeTimer = 0
const bootError = ref('')

const screen = computed(() => SCREENS[route.value] || Overview)
const dark = computed(() => !!data.value?.dark)
const uiStyle = computed(() => (data.value?.ui?.style === 'Neo' ? 'neo' : 'm3e'))
const amoled = computed(() => !!data.value?.ui?.amoled)
const winWide = ref(typeof window !== 'undefined' ? window.innerWidth > window.innerHeight : false)
function syncWinWide() {
  winWide.value = window.innerWidth > window.innerHeight
}
const scheduleGridActive = computed(
  () => route.value === 'schedule' && (winWide.value || data.value?.ui?.scheduleViewMode !== 'day'),
)

/* ---------------- 伪装状态栏（五个页面共用） ---------------- */

const { time: clockTime } = useClock({ every: 1000 })

const clock = computed(() => hhmm(clockTime.value.getHours() * 60 + clockTime.value.getMinutes()))
const nowMin = computed(() => clockTime.value.getHours() * 60 + clockTime.value.getMinutes())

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

const navList = computed(() => (data.value?.nav?.length ? data.value.nav : DEFAULT_NAV))
const tabs = computed(() =>
  navList.value.filter((t) => t.visible).map((t) => ({ id: t.id, label: t.label, icon: tabIcon(t.id) })),
)

const dockIndex = computed(() => Math.max(0, tabs.value.findIndex((t) => t.id === route.value)))

function syncChrome() {
  const root = document.documentElement
  root.dataset.theme = dark.value ? 'dark' : 'light'
  root.dataset.ui = uiStyle.value
  root.dataset.amoled = dark.value && amoled.value ? 'true' : 'false'
  root.style.setProperty('--scale', String(data.value?.fontScale || 1))

  const palette = data.value?.palette
  if (uiStyle.value === 'm3e' && palette) {
    for (const [key, cssVar] of Object.entries(PALETTE_CSS_MAP)) {
      if (palette[key]) root.style.setProperty(cssVar, palette[key])
      else root.style.removeProperty(cssVar)
    }
  } else {
    for (const cssVar of Object.values(PALETTE_CSS_MAP)) {
      root.style.removeProperty(cssVar)
    }
  }

  const themeBg =
    uiStyle.value === 'm3e' && palette?.bg
      ? palette.bg
      : dark.value
        ? '#24262C'
        : '#E7EAF1'
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', themeBg)
}

function applyRouteHint() {
  const hint = data.value?.routeHint
  if (!hint) return
  if (hint === 'checkin') {
    route.value = 'overview'
    checkinOpenHint.value += 1
  } else if (tabs.value.some((t) => t.id === hint)) {
    route.value = hint
  }
  data.value = { ...data.value, routeHint: null }
  if (B.isNative()) B.consumeRouteHint()
}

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

function patchDav(next) {
  patch({ dav: { ...(data.value?.dav || {}), ...next } })
}

function patchAutoRefresh(scope, next) {
  const key = scope === 'card' ? 'cardRefresh' : 'eduRefresh'
  patch({ [key]: { ...(data.value?.[key] || {}), ...next } })
}

function patchUi(nextUi, extra = {}) {
  const mergedUi = { ...(data.value?.ui || {}), ...nextUi }
  const nextDark = extra.dark !== undefined ? extra.dark : dark.value
  const next = { ...extra, ui: mergedUi }
  if (!B.isNative()) {
    next.palette = resolveMockPalette({
      seedColor: mergedUi.seedColor,
      dark: nextDark,
      amoled: mergedUi.amoled,
    })
  }
  patch(next)
}

/* ---------------- 动作 ---------------- */

function onAction(name, payload) {
  switch (name) {
    case 'toggle-dark': {
      const next = !dark.value
      patchUi({}, { dark: next })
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
      patchUi({}, { themeMode: mode, dark: nextDark })
      if (B.isNative()) B.setThemeMode(mode)
      break
    }
    case 'ui-style': {
      const style = payload === 'Neo' ? 'Neo' : 'M3E'
      patchUi({ style })
      if (B.isNative()) B.setUiStyle(style)
      else flash(style === 'M3E' ? '已切换为 Material 3 Expressive' : '已切换为经典拟态')
      break
    }
    case 'dynamic-color': {
      const on = !!payload
      patchUi({ dynamicColor: on })
      if (B.isNative()) B.setDynamicColor(on)
      break
    }
    case 'seed-color': {
      const seedColor = String(payload || 'GoogleBlue')
      patchUi({ seedColor })
      if (B.isNative()) B.setSeedColor(seedColor)
      break
    }
    case 'amoled': {
      const on = !!payload
      patchUi({ amoled: on })
      if (B.isNative()) B.setAmoled(on)
      break
    }
    case 'schedule-view': {
      const mode = payload === 'day' ? 'day' : 'week'
      patchUi({ scheduleViewMode: mode })
      if (B.isNative()) B.setScheduleViewMode(mode)
      break
    }
    case 'hide-weekend': {
      const on = !!payload
      patchUi({ hideEmptyWeekend: on })
      if (B.isNative()) B.setHideEmptyWeekend(on)
      break
    }
    case 'schedule-days': {
      const days = Number(payload) === 7 ? 7 : 5
      patchUi({ scheduleDays: days })
      if (B.isNative()) B.setScheduleDays(days)
      break
    }
    case 'week-index': {
      const weeks = data.value?.allWeeks || []
      const idx = weeks.length ? Math.max(0, Math.min(weeks.length - 1, Number(payload) || 0)) : Math.max(0, Number(payload) || 0)
      const targetWeek = weeks[idx]
      const nextWeek = targetWeek ? { ...(data.value?.week || {}), no: targetWeek.no } : data.value?.week
      patch({ weekIndex: idx, ...(nextWeek ? { week: nextWeek } : {}) })
      if (B.isNative()) B.setWeekIndex(idx)
      break
    }
    case 'open-exam-course': {
      if (!tabs.value.some((t) => t.id === 'exam')) {
        flash('考试页已隐藏')
        break
      }
      examPrefill.value = { course: String(payload || ''), ts: Date.now() }
      route.value = 'exam'
      break
    }
    case 'exam-prefill-clear': {
      examPrefill.value = null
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
      const m = Number(payload?.minutes) || 60
      patchAutoRefresh(scope, { minutes: m })
      if (B.isNative()) B.setAutoRefreshMinutes(scope, m)
      break
    }
    case 'week-jump': {
      if (!tabs.value.some((t) => t.id === 'schedule')) {
        flash('课表页已隐藏')
        break
      }
      const weeks = data.value?.allWeeks || []
      const idx = weeks.length ? Math.max(0, Math.min(weeks.length - 1, Number(payload) || 0)) : Math.max(0, Number(payload) || 0)
      const targetWeek = weeks[idx]
      const nextWeek = targetWeek ? { ...(data.value?.week || {}), no: targetWeek.no } : data.value?.week
      patch({ weekIndex: idx, ...(nextWeek ? { week: nextWeek } : {}) })
      route.value = 'schedule'
      if (B.isNative()) B.jumpWeek(idx)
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
    case 'full-logout':
      if (B.isNative()) B.fullLogout()
      else flash('完全退出只在 App 内可用')
      break
    case 'open-dav':
      settingsSubpage.value = 'dav'
      route.value = 'settings'
      break
    case 'consume-subpage':
      settingsSubpage.value = ''
      break
    case 'help':
      helpOpen.value = true
      break
    case 'update':
      if (B.isNative()) B.checkUpdate()
      else flash('当前已是最新版本')
      break
    case 'week': {
      const weeks = data.value?.allWeeks || []
      const curIdx = Number(data.value?.weekIndex ?? Math.max(0, (data.value?.week?.no || 1) - 1))
      const nextIdx = weeks.length ? Math.max(0, Math.min(weeks.length - 1, curIdx + payload)) : Math.max(0, curIdx + payload)
      const targetWeek = weeks[nextIdx]
      patch({
        weekIndex: nextIdx,
        ...(targetWeek ? { week: { ...(data.value?.week || {}), no: targetWeek.no } } : {}),
      })
      if (B.isNative()) B.stepWeek(payload)
      break
    }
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
    case 'card-recharge':
      if (B.isNative()) B.rechargeCard(payload)
      else flash('校园卡充值只在 App 内可用')
      break
    case 'power-refresh':
      if (B.isNative()) B.refreshPower()
      else flash('刷新电费只在 App 内可用')
      break
    case 'power-recharge':
      if (B.isNative()) B.rechargePower(payload?.amount, payload?.roomId)
      else flash('寝室电费充值只在 App 内可用')
      break
    case 'card-unbind':
      if (B.isNative()) B.unbindCard()
      else flash('解绑只在 App 内可用')
      break
    case 'edu-auto-save':
      if (B.isNative()) B.saveEduAuto(payload?.account || '', payload?.password || '')
      else flash('教务自动登录只在 App 内可用')
      break
    case 'edu-local-save':
      if (B.isNative()) B.saveEduLocal(payload?.account || '', payload?.password || '')
      else flash('本地记忆密码只在 App 内可用')
      break
    case 'edu-auto-off':
      if (B.isNative()) B.clearEduAuto()
      else flash('教务自动登录只在 App 内可用')
      break
    case 'sso-auto-save':
      if (B.isNative()) B.saveSsoAuto(payload?.account || '', payload?.password || '')
      else flash('统一身份本地密码只在 App 内可用')
      break
    case 'sso-auto-login': {
      const on = !!payload
      if (B.isNative()) B.setSsoAutoLogin(on)
      else {
        patch({ ssoAuto: { ...(data.value?.ssoAuto || {}), autoLogin: on, blockedReason: '' } })
        flash(on ? '统一身份自动过滑块重登已开（仅预览）' : '统一身份自动重登已关（仅预览）')
      }
      break
    }
    case 'sso-simulate-offline':
      if (B.isNative()) B.simulateSsoOffline()
      else {
        patch({
          card: { ...(data.value?.card || {}), bound: false, canRecharge: false, error: '已模拟掉线（预览）' },
          ssoAuto: {
            ...(data.value?.ssoAuto || {}),
            testOk: null,
            testMessage: '已模拟清空当前会话（仅预览）',
          },
        })
        flash('已模拟掉线（仅预览）')
      }
      break
    case 'sso-test-auto-login':
      if (B.isNative()) B.testSsoAutoLogin()
      else {
        patch({
          ssoAuto: {
            ...(data.value?.ssoAuto || {}),
            testBusy: false,
            testOk: true,
            testMessage: '模拟重登测试只能在 App 真机执行',
          },
        })
        flash('自动重登测试只在 App 内可用')
      }
      break
    case 'sso-auto-off':
      if (B.isNative()) B.clearSsoAuto()
      else flash('统一身份本地密码只在 App 内可用')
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
    case 'class-reminder': {
      const on = !!payload
      patch({ notify: { ...(data.value?.notify || {}), classReminderOn: on } })
      if (B.isNative()) {
        B.setClassReminder(on)
        if (on && !data.value?.notify?.notificationsAllowed) B.requestNotificationPermission()
      } else {
        flash(on ? '课前 15 分钟提醒已开（仅预览）' : '课前提醒已关（仅预览）')
      }
      break
    }
    case 'power-low-alert': {
      const on = !!payload
      patch({ notify: { ...(data.value?.notify || {}), powerLowAlertOn: on } })
      if (B.isNative()) {
        B.setPowerLowAlert(on)
        if (on && !data.value?.notify?.notificationsAllowed) B.requestNotificationPermission()
      } else {
        flash(on ? '低于 10 度电费提醒已开（仅预览）' : '低电费提醒已关（仅预览）')
      }
      break
    }
    case 'checkin-reminder': {
      const on = !!payload
      patch({ notify: { ...(data.value?.notify || {}), checkinReminderOn: on } })
      if (B.isNative()) {
        B.setCheckinReminder(on)
        if (on && !data.value?.notify?.notificationsAllowed) B.requestNotificationPermission()
      } else {
        flash(on ? '晚间查寝提醒已开（仅预览）' : '晚间查寝提醒已关（仅预览）')
      }
      break
    }
    case 'checkin-refresh':
      if (B.isNative()) B.refreshCheckin(!!payload)
      else flash('查寝状态刷新只在 App 内可用')
      break
    case 'checkin-locate':
      if (B.isNative()) B.locateCheckin()
      else flash('真实定位只在 App 内可用')
      break
    case 'checkin-submit':
      if (B.isNative()) B.submitCheckin()
      else flash('定位签到只在 App 内可用')
      break
    case 'checkin-open-web':
      if (B.isNative()) B.openCheckinWeb()
      else flash('官方查寝页只在 App 内可用')
      break
    case 'bath-refresh':
      if (B.isNative()) B.refreshBath()
      else flash('已刷新浴室列表（仅预览）')
      break
    case 'bath-set-default': {
      const code = String(payload || '')
      if (B.isNative()) B.setBathDefaultRoom(code)
      else {
        const bath = data.value?.bath || {}
        const room = (bath.bathrooms || []).find((r) => r.code === code)
        patch({
          bath: {
            ...bath,
            defaultCode: code,
            selectedCode: code,
            selectedSlot: room?.slots?.[0] || '',
            freeTerminals: 128,
            message: room ? `已将「${room.name}」设为默认浴室` : null,
            messageErr: false,
          },
        })
      }
      break
    }
    case 'bath-select-room': {
      const code = String(payload || '')
      if (B.isNative()) B.selectBathRoom(code)
      else {
        const bath = data.value?.bath || {}
        const room = (bath.bathrooms || []).find((r) => r.code === code)
        patch({
          bath: {
            ...bath,
            selectedCode: code,
            selectedSlot: room?.slots?.[0] || '',
            freeTerminals: 128,
            message: null,
          },
        })
      }
      break
    }
    case 'bath-select-slot': {
      const slot = String(payload || '')
      if (B.isNative()) B.selectBathSlot(slot)
      else {
        const bath = data.value?.bath || {}
        patch({ bath: { ...bath, selectedSlot: slot, message: null } })
      }
      break
    }
    case 'bath-order': {
      const code = String(payload?.code || '')
      const slot = String(payload?.slot || '')
      if (B.isNative()) B.orderBath(code, slot)
      else {
        const bath = data.value?.bath || {}
        const room = (bath.bathrooms || []).find((r) => r.code === code)
        const genCode = String(Math.floor(100000 + Math.random() * 900000))
        const [beginTime = '00:00', endTime = '23:59'] = slot.split('-').map((s) => s.trim())
        patch({
          bath: {
            ...bath,
            defaultCode: bath.defaultCode || code,
            activeOrder: {
              orderNo: String(Date.now()),
              bathroomCode: code,
              bathroomName: room?.name || '开元校区第二浴池',
              orderDate: data.value?.today?.date || '',
              beginTime,
              endTime,
              verificationCode: genCode,
              verificationType: '六位预约码',
            },
            message: `预约成功 · 用水码 ${genCode}`,
            messageErr: false,
          },
        })
      }
      break
    }
    case 'bath-revoke': {
      const orderNo = String(payload || '')
      if (B.isNative()) B.revokeBath(orderNo)
      else {
        const bath = data.value?.bath || {}
        patch({
          bath: {
            ...bath,
            activeOrder: null,
            message: '已取消浴室预约',
            messageErr: false,
          },
        })
      }
      break
    }
    case 'copy-text': {
      const val = String(payload?.text || '')
      const label = String(payload?.label || '内容')
      if (!val) break
      if (B.isNative()) {
        if (B.copyText(val)) flash(`已复制${label}`)
      } else if (navigator?.clipboard?.writeText) {
        navigator.clipboard.writeText(val).then(
          () => flash(`已复制${label}`),
          () => flash('复制失败'),
        )
      } else {
        flash(`已复制${label}`)
      }
      break
    }
    case 'keep-alive': {
      const on = !!payload
      patch({
        notify: {
          ...(data.value?.notify || {}),
          keepAliveOn: on,
          keepAliveScheduled: on,
        },
      })
      if (B.isNative()) B.setKeepAlive(on)
      else flash(on ? '后台保活探针已开（仅预览）' : '后台保活探针已关（仅预览）')
      break
    }
    case 'keep-alive-now':
      if (B.isNative()) B.runKeepAliveNow()
      else flash('立即探测只在 App 内可用')
      break
    case 'health-refresh':
      if (B.isNative()) B.refreshBackgroundHealth()
      else flash('已刷新状态（仅预览）')
      break
    case 'req-notify-perm':
      if (B.isNative()) B.requestNotificationPermission()
      else flash('权限申请只在 App 内可用')
      break
    case 'req-battery-opt':
      if (B.isNative()) B.requestBatteryOptimization()
      else flash('电池优化设置只在 App 内可用')
      break
    case 'req-exact-alarm':
      if (B.isNative()) B.requestExactAlarmPermission()
      else flash('闹钟权限设置只在 App 内可用')
      break
    case 'open-app-settings':
      if (B.isNative()) B.openAppDetailsSettings()
      else flash('应用详情设置只在 App 内可用')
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
 * 从触点往上找内层滚动容器（竖向整周课表滚动 / 横向滑动日期条 / 课表横滑容器）。
 * 只要触点落在内层可滚容器上就彻底放手，避免下拉刷新与课表横向/纵向手势打架。
 */
function innerScroller(node) {
  let n = node
  while (n && n !== contentEl.value) {
    if (n.classList?.contains('week-strip-pager') || n.classList?.contains('week-grid-pager')) {
      return n
    }
    const cs = getComputedStyle(n)
    if (n.scrollHeight > n.clientHeight + 1 && (cs.overflowY === 'auto' || cs.overflowY === 'scroll')) {
      return n
    }
    if (n.scrollWidth > n.clientWidth + 1 && (cs.overflowX === 'auto' || cs.overflowX === 'scroll')) {
      return n
    }
    n = n.parentElement
  }
  return null
}

const PULL_TRIGGER = 78
const PULL_MAX = 132

const refreshing = computed(() => !!data.value?.refresh?.busy)
const pulling = computed(() => pull.value > 0 && !refreshing.value)
const pullProgress = computed(() => Math.min(1, pull.value / PULL_TRIGGER))
const litCount = computed(() => Math.ceil(pullProgress.value * 3))
const pullLabel = computed(() => (armed.value ? '松开刷新' : '下拉刷新'))
const RING_ARC = 16
const ringPull = computed(() => ({
  strokeDasharray: `${RING_ARC} ${100 - RING_ARC}`,
  strokeDashoffset: `${(-(pull.value / PULL_MAX) * 140).toFixed(1)}`,
}))
const mark = computed(() => data.value?.refresh?.mark || 'None')
const reason = computed(() => data.value?.refresh?.reason || '')
const stale = ref(false)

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

function onTouchStart(e) {
  if (stale.value === false && mark.value !== 'None') stale.value = true
  pullActive = false
  pull.value = 0
  armed.value = false
  axis = ''

  const el = contentEl.value
  if (!el || el.scrollTop > 0 || e.touches.length !== 1 || refreshing.value) return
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

  if (dy <= 0) {
    pull.value = 0
    armed.value = false
    if (e.cancelable) e.preventDefault()
    return
  }

  const d = Math.min(PULL_MAX, dy * 0.62)
  pull.value = d
  armed.value = d >= PULL_TRIGGER
  if (e.cancelable) e.preventDefault()
}

function onTouchEnd() {
  if (!pullActive) return
  pullActive = false
  const go = armed.value
  pull.value = 0
  armed.value = false
  if (go && !refreshing.value) doRefresh()
}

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

function onScroll() {
  scrollY.value = contentEl.value?.scrollTop || 0
}

window.__neoDebug = () => ({
  hasData: !!data.value,
  route: route.value,
  uiStyle: uiStyle.value,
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

watch(route, () => {
  const zero = () => {
    const el = contentEl.value
    if (el) el.scrollTop = 0
  }
  nextTick(zero)
  setTimeout(zero, 60)
  setTimeout(zero, 180)
})

watch(contentEl, (el) => {
  if (el) bindPull()
})

watch(
  () => data.value?.toast,
  (v) => {
    if (!v) return
    flash(v)
    if (B.isNative()) B.consumeToast()
  },
)

watch(
  () => tabs.value.map((t) => t.id).join(','),
  () => {
    if (!tabs.value.some((t) => t.id === route.value)) route.value = tabs.value[0]?.id || 'overview'
  },
)

watch(mark, (v) => {
  if (v !== 'None') stale.value = false
})

watch(refreshing, (v) => {
  if (v) stale.value = false
})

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
    applyRouteHint()
  }
}
function onVisibleDay() {
  if (!document.hidden) checkDay()
}

onMounted(() => {
  syncWinWide()
  window.addEventListener('resize', syncWinWide)
  window.addEventListener('orientationchange', syncWinWide)
  bindPull()
  dayTimer = window.setInterval(checkDay, 30000)
  document.addEventListener('visibilitychange', onVisibleDay)
  try {
    B.onState((next) => {
      data.value = next
      syncChrome()
      applyRouteHint()
    })
    if (B.isNative()) B.ready()

    const initial = B.readState()
    if (initial) {
      data.value = initial
      syncChrome()
      applyRouteHint()
      return
    }

    data.value = buildMock()
    syncChrome()
    applyRouteHint()

    let tries = 0
    probeTimer = setInterval(() => {
      const late = B.readState()
      if (late) {
        data.value = late
        syncChrome()
        applyRouteHint()
        clearInterval(probeTimer)
      } else if (++tries > 6) {
        clearInterval(probeTimer)
      }
    }, 150)
  } catch (e) {
    bootError.value = `启动失败：${(e && (e.stack || e.message)) || e}`
    console.error(e)
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', syncWinWide)
  window.removeEventListener('orientationchange', syncWinWide)
  unbindPull()
  clearInterval(probeTimer)
  clearInterval(dayTimer)
  clearTimeout(tipTimer)
  document.removeEventListener('visibilitychange', onVisibleDay)
})
</script>

<template>
  <div class="app" :class="{ 'kbd-open': kbdOpen }">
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
            :rx="uiStyle === 'm3e' ? 18 : 17"
            :ry="uiStyle === 'm3e' ? 18 : 17"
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

    <main :key="route" ref="contentEl" class="content" :class="{ 'content--schedule-grid': scheduleGridActive }">
      <div v-if="!data" class="wrap">
        <div class="empty" style="padding-top: 120px">{{ bootError || '正在载入…' }}</div>
      </div>
      <component
        v-else
        :is="screen"
        :key="route"
        :data="data"
        :dark="dark"
        :prefill-course="route === 'exam' ? examPrefill : null"
        :initial-page="route === 'settings' ? settingsSubpage : ''"
        :open-checkin-hint="route === 'overview' ? checkinOpenHint : 0"
        class="rise"
        @action="onAction"
      />
    </main>

    <transition name="tip">
      <div v-if="tip" class="toast raised-sm">{{ tip }}</div>
    </transition>

    <Help v-if="helpOpen" :data="data || {}" @close="helpOpen = false" />

    <Dock v-model="route" :tabs="tabs" :progress="dockIndex" :ui-style="uiStyle" @tap="onTab" />
  </div>
</template>
