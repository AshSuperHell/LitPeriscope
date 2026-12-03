/**
 * 与原生之间的唯一通道。
 *
 * 原生侧 WebBridge 用 @JavascriptInterface 暴露同名方法；在浏览器里跑（vite dev）
 * 时 window.AndroidBridge 不存在，[available] 为 false，页面自动退回 mock 数据。
 * 这样改样式不用装 APK，改数据通路必须装。
 */

export function bridge() {
  return typeof window !== 'undefined' ? window.AndroidBridge : undefined
}

export const isNative = () => !!bridge()

function call(name, ...args) {
  const api = bridge()
  if (!api || typeof api[name] !== 'function') return undefined
  try {
    return api[name](...args)
  } catch (e) {
    console.warn('[bridge]', name, e)
    return undefined
  }
}

/** 启动时的一份完整快照。原生没准备好时返回 null。 */
export function readState() {
  const raw = call('state')
  if (!raw) return null
  try {
    return typeof raw === 'string' ? JSON.parse(raw) : raw
  } catch (e) {
    console.warn('[bridge] state 解析失败', e)
    return null
  }
}

export const setDark = (dark) => call('setDark', !!dark)
export const setThemeMode = (mode) => call('setThemeMode', String(mode || 'Light'))
export const setFontScale = (name) => call('setFontScale', name)
export const openLogin = () => call('openLogin')
export const refresh = () => call('refresh')
export const logout = () => call('logout')
export const fullLogout = () => call('fullLogout')
export const ready = () => call('ready')
export const haptic = (kind = 'tap') => call('haptic', kind)
export const toast = (text) => call('toast', text)
export const consumeToast = () => call('consumeToast')
export const stepWeek = (delta) => call('stepWeek', delta)
/** 定位到某一周（0 基）并打开课表。 */
export const jumpWeek = (index) => call('jumpWeek', Number(index) || 0)
/** 直接同步当前查看的周索引（0 基），用于滑动翻周后持久化。 */
export const setWeekIndex = (index) => call('setWeekIndex', Number(index) || 0)
/** 界面风格：'M3E' | 'Neo'。 */
export const setUiStyle = (style) => call('setUiStyle', String(style || 'M3E'))
/** 动态取色开关（Android 12+ Material You）。 */
export const setDynamicColor = (on) => call('setDynamicColor', !!on)
/** 内置种子色 ID。 */
export const setSeedColor = (id) => call('setSeedColor', String(id || 'GoogleBlue'))
/** 纯黑 AMOLED 深色模式。 */
export const setAmoled = (on) => call('setAmoled', !!on)
/** 竖屏课表默认视图：'week' | 'day'。 */
export const setScheduleViewMode = (mode) => call('setScheduleViewMode', String(mode || 'week'))
/** 无课周末自动收起。 */
export const setHideEmptyWeekend = (on) => call('setHideEmptyWeekend', !!on)
/** 课表每周显示天数：5 | 7。 */
export const setScheduleDays = (days) => call('setScheduleDays', Number(days) === 7 ? 7 : 5)
/** 消费一次性的启动路由提示（如从桌面小组件点进课表）。 */
export const consumeRouteHint = () => call('consumeRouteHint')
/**
 * 检查更新。
 *
 * **不要传参数**：原生 `checkUpdate()` 是零参方法，当前版本由原生自己拿着。
 * 之前这里写成 `call('checkUpdate', version)`，多带了一个 undefined，
 * WebView 的 JS 桥按参数个数找不到方法，异常被下面的 catch 吞掉——
 * 表现就是按钮点了没反应、没有动效、也没有任何反馈。
 */
export const checkUpdate = () => call('checkUpdate')
/** 交给系统浏览器打开：下载 APK、看仓库都用它。 */
export const openUrl = (url) => call('openUrl', String(url || ''))

/* ---- 手动考试 ---- */

/** 保存一场考试。字段见原生 WebBridge.ExamDraft；校验在原生做，失败会 toast。 */
export const saveExam = (draft) => call('saveExam', JSON.stringify(draft || {}))
export const deleteExam = (id) => call('deleteExam', String(id || ''))
export const setExamTerm = (code) => call('setExamTerm', String(code || ''))

/* ---- 导航与概览排布 ---- */

export const moveTab = (id, up) => call('moveTab', String(id || ''), !!up)
export const setTabVisible = (id, visible) => call('setTabVisible', String(id || ''), !!visible)
export const resetNav = () => call('resetNav')

export const moveOverview = (id, up) => call('moveOverview', String(id || ''), !!up)
export const setOverviewVisible = (id, visible) => call('setOverviewVisible', String(id || ''), !!visible)
export const resetOverview = () => call('resetOverview')

/* ---- 偏好 ---- */

export const setNameMode = (mode) => call('setNameMode', mode)
export const setNickname = (value) => call('setNickname', String(value || ''))
export const setHaptics = (on) => call('setHaptics', !!on)
/** 定时刷新：scope = 'edu' | 'card'。 */
export const setAutoRefresh = (scope, on) => call('setAutoRefresh', String(scope), !!on)
export const setAutoRefreshMinutes = (scope, minutes) =>
  call('setAutoRefreshMinutes', String(scope), Number(minutes) || 60)

/* ---- 校园卡 ---- */

export const bindCard = () => call('bindCard')
export const refreshCard = () => call('refreshCard')
export const rechargeCard = (amount) => call('rechargeCard', Number(amount) || 0)
export const rechargePower = (amount, roomId = '') => call('rechargePower', String(amount ?? ''), String(roomId || ''))
export const refreshPower = () => call('refreshPower')
export const unbindCard = () => call('unbindCard')

/* ---- 教务自动登录 / 本地记住密码 ---- */

/** 保存并验证教务自动登录（教务登录口学号 + 密码）。 */
export const saveEduAuto = (account, password) => call('saveEduAuto', account, password)
export const saveEduLocal = (account, password) => call('saveEduLocal', account, password)
export const clearEduAuto = () => call('clearEduAuto')
export const saveSsoAuto = (account, password) => call('saveSsoAuto', account, password)
export const setSsoAutoLogin = (on) => call('setSsoAutoLogin', !!on)
export const simulateSsoOffline = () => call('simulateSsoOffline')
export const testSsoAutoLogin = () => call('testSsoAutoLogin')
export const clearSsoAuto = () => call('clearSsoAuto')

/* ---- WebDAV ---- */

export const applyDavPreset = (name) => call('applyDavPreset', name)
export const setDavServer = (v) => call('setDavServer', String(v || ''))
export const setDavDirectory = (v) => call('setDavDirectory', String(v || ''))
export const setDavUser = (v) => call('setDavUser', String(v || ''))
export const setDavPassword = (v) => call('setDavPassword', String(v || ''))
export const setDavAutoUpload = (on) => call('setDavAutoUpload', !!on)
export const setDavAutoDownload = (on) => call('setDavAutoDownload', !!on)
export const testDav = () => call('testDav')
export const davUpload = () => call('davUpload')
export const davDownload = () => call('davDownload')
export const davConfirmImport = () => call('davConfirmImport')
export const davCancelImport = () => call('davCancelImport')
export const dismissDavMessage = () => call('dismissDavMessage')

/* ---- 帮助文档 ---- */

/** 本地缓存的手册，同步返回 `{text, time, source}`。没有缓存时 text 为空串。 */
export function helpDoc() {
  const raw = call('helpDoc')
  if (!raw) return null
  try {
    return typeof raw === 'string' ? JSON.parse(raw) : raw
  } catch (e) {
    console.warn('[bridge] helpDoc 解析失败', e)
    return null
  }
}

/** 触发后台拉取；结果异步走 [onHelp]。 */
export const fetchHelp = () => call('fetchHelp')

/* ---- 统一身份诊断日志与提醒/后台保活 ---- */

export const setClassReminder = (on) => call('setClassReminder', !!on)
export const setPowerLowAlert = (on) => call('setPowerLowAlert', !!on)
export const setCheckinReminder = (on) => call('setCheckinReminder', !!on)
export const refreshCheckin = (withLocation = false) => call('refreshCheckin', !!withLocation)
export const locateCheckin = () => call('locateCheckin')
export const submitCheckin = () => call('submitCheckin')
export const openCheckinWeb = () => call('openCheckinWeb')
export const refreshBath = () => call('refreshBath')
export const setBathDefaultRoom = (code) => call('setBathDefaultRoom', String(code || ''))
export const selectBathRoom = (code) => call('selectBathRoom', String(code || ''))
export const selectBathSlot = (slot) => call('selectBathSlot', String(slot || ''))
export const orderBath = (code, slot) => call('orderBath', String(code || ''), String(slot || ''))
export const revokeBath = (orderNo) => call('revokeBath', String(orderNo || ''))
export const setKeepAlive = (on) => call('setKeepAlive', !!on)
export const runKeepAliveNow = () => call('runKeepAliveNow')
export const refreshBackgroundHealth = () => call('refreshBackgroundHealth')
export const requestNotificationPermission = () => call('requestNotificationPermission')
export const requestBatteryOptimization = () => call('requestBatteryOptimization')
export const requestExactAlarmPermission = () => call('requestExactAlarmPermission')
export const openAppDetailsSettings = () => call('openAppDetailsSettings')

export const authLog = () => String(call('authLog') || '')
export const clearAuthLog = () => call('clearAuthLog')
export const exportAuthLog = () => call('exportAuthLog')
export const shareAuthLog = () => call('shareAuthLog')
export const copyText = (text) => !!call('copyText', String(text || ''))

/**
 * 原生把新状态推过来时走这里。
 *
 * 用「注册一个全局函数」而不是轮询：Kotlin 侧 state 是 StateFlow，
 * 主题/数据一变就 evaluateJavascript 一次，Web 侧只在收到时重渲染。
 * 先注册再取初值——反过来的话启动那一下的推送会丢掉。
 */
let helpHandler = null

/** 手册拉取结果（成功或失败都会来）。注册顺序无关，因为跳转发生在 push 里。 */
export function onHelp(fn) {
  helpHandler = fn
}

export function onState(fn) {
  window.__neo = {
    apply(payload) {
      let data = payload
      if (typeof data === 'string') {
        try {
          data = JSON.parse(data)
        } catch (e) {
          console.warn('[bridge] push 解析失败', e)
          return
        }
      }
      if (data) fn(data)
    },
    help(payload) {
      if (!helpHandler) return
      let data = payload
      if (typeof data === 'string') {
        try {
          data = JSON.parse(data)
        } catch (e) {
          console.warn('[bridge] help 推送解析失败', e)
          return
        }
      }
      if (data) helpHandler(data)
    },
  }
}
