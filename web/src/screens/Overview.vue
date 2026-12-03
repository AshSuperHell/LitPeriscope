<script setup>
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import Icon from '../components/Icon.vue'
import Sheet from '../components/Sheet.vue'
import * as B from '../lib/bridge'
import { useClock } from '../lib/clock'
import { courseTone, minutes, splitDate } from '../lib/format'

/**
 * 概览。
 *
 * 版式照原生的 OverviewScreen：标题是大字的「问候，名字」，下面是日期小字；
 * 卡片顺序与显隐跟着快照里的 `overview` 走，用户可在设置里改。
 *
 * 五处：课程状态时间轴 / 考试倒计时 / 时钟 + 校园卡 + 寝室电费 / 学期进度 / 这一周。
 * 「课程状态」回答「我现在该干什么」，折叠态一行结论 + 一枚徽标，点开是今天的行程；
 * 空闲时展开的是「下次什么时候上课」那天的课表，而不是今天的空流水账。
 */
const props = defineProps({
  data: { type: Object, required: true },
  dark: Boolean,
  openCheckinHint: { type: Number, default: 0 },
})
const emit = defineEmits(['action'])

const expanded = ref(false)

/**
 * 会走的「现在」，整页只此一份。
 *
 * 状态轴、指针、还剩多少分、页头那只钟，全都读它 —— 之前页头的钟在走、
 * 判断"在上课没"用的却是挂载那一刻的死数字，于是同一屏能同时出现
 * 「09:40」和「还剩 46 分」。
 */
const { time: clockTime, now } = useClock({ every: 1000 })

const isM3e = computed(() => props.data.ui?.style !== 'Neo')

const today = computed(() => props.data.today || {})
const week = computed(() => props.data.week || {})
const stats = computed(() => props.data.stats || {})
const power = computed(() => props.data.power || {})
const powerKwhNum = computed(() => {
  const raw = String(power.value?.kwh ?? '').trim()
  if (!raw) return null
  const n = Number(raw)
  return Number.isFinite(n) ? n : null
})
const isLowPower = computed(() => powerKwhNum.value !== null && powerKwhNum.value < 10)
const days = computed(() => props.data.weekDays || [])
const showColdStart = computed(
  () => props.data.hasSnapshot === false && !props.data.user?.loggedIn,
)

const lessons = computed(() =>
  [...(props.data.todayLessons || [])].sort((a, b) => minutes(a.startTime) - minutes(b.startTime)),
)

/**
 * 今天的考试。
 *
 * 考试不是课，但当天它实实在在占掉一段时间 —— 轴和表只回答「今天」，
 * 所以这里按日期过滤，明天以后的考试留给下面那张倒计时卡。
 */
const todayExams = computed(() => {
  const d = today.value.date
  if (!d) return []
  return (props.data.exams || [])
    .filter((e) => String(e.date) === String(d) && e.startTime && e.endTime)
    .sort((a, b) => minutes(a.startTime) - minutes(b.startTime))
})

const DEFAULT_SECTIONS = ['timeline', 'card', 'grades', 'bath', 'checkin', 'exams', 'semester', 'week']
const sections = computed(() => {
  const list = props.data.overview?.length
    ? props.data.overview
    : DEFAULT_SECTIONS.map((id) => ({ id, visible: true }))
  return list.filter((s) => s.visible && DEFAULT_SECTIONS.includes(s.id))
})

const card = computed(() => props.data.card || {})
const bath = computed(() => props.data.bath || {})

const renderBlocks = computed(() => {
  const list = sections.value
  const blocks = []
  let heroUsed = false
  let i = 0
  while (i < list.length) {
    const cur = list[i].id
    const nextId = list[i + 1]?.id
    if (
      !heroUsed &&
      ((cur === 'card' && nextId === 'grades') || (cur === 'grades' && nextId === 'card'))
    ) {
      blocks.push({ key: `hero-${cur}-${nextId}`, kind: 'hero-pair', order: [cur, nextId] })
      heroUsed = true
      i += 2
      continue
    }
    if (!heroUsed && (cur === 'card' || cur === 'grades')) {
      blocks.push({ key: `hero-${cur}`, kind: 'hero-single', item: cur })
      heroUsed = true
      i += 1
      continue
    }
    if ((cur === 'bath' && nextId === 'checkin') || (cur === 'checkin' && nextId === 'bath')) {
      blocks.push({ key: `tools-${cur}-${nextId}`, kind: 'tools-pair', order: [cur, nextId] })
      i += 2
      continue
    }
    blocks.push({ key: cur, kind: cur })
    i += 1
  }
  return blocks
})

const cardSheet = ref(false)
const cardRechargeSheet = ref(false)
const rechargePresets = [10, 20, 50, 100, 200]
const rechargeAmountText = ref('10')
const rechargeAmount = computed(() => Number(rechargeAmountText.value))
const rechargeAmountValid = computed(() =>
  Number.isInteger(rechargeAmount.value) && rechargeAmount.value >= 10 && rechargeAmount.value <= 500,
)
const canRechargeCard = computed(() => !!(card.value.bound && card.value.canRecharge))
watch(canRechargeCard, (allowed) => {
  if (!allowed) cardRechargeSheet.value = false
})

function openCardRechargeSheet() {
  if (!canRechargeCard.value) return
  rechargeAmountText.value = '10'
  cardRechargeSheet.value = true
}

function setRechargeAmount(event) {
  const input = event.target
  if (/^\d*$/.test(input.value)) rechargeAmountText.value = input.value
  input.value = rechargeAmountText.value
}

function submitCardRecharge() {
  if (canRechargeCard.value && rechargeAmountValid.value && !card.value.recharging) {
    emit('action', 'card-recharge', rechargeAmount.value)
  }
}

const bathSheet = ref(false)
const bathRoomPickerOpen = ref(false)
const bathHistorySheet = ref(false)
const bathRevokeConfirm = ref(false)
const powerSheet = ref(false)
const powerRechargeSheet = ref(false)
const powerRechargeAmount = ref('')
const powerRechargeRoomId = ref('')
const powerDevices = computed(() => (power.value.devices || []).filter((device) => device.roomId?.trim()))
const canRechargePower = computed(() => !!power.value.canRecharge && !!power.value.room?.trim() && powerDevices.value.length > 0)
const powerRechargeDevice = computed(() =>
  powerDevices.value.find((device) => device.roomId === powerRechargeRoomId.value) || powerDevices.value[0],
)
const powerRechargeKwh = computed(() => {
  const device = powerRechargeDevice.value
  return device?.syl || (device?.room === power.value.room || powerDevices.value.length === 1 ? power.value.kwh : '')
})
const powerAmountValid = computed(() =>
  /^\d+(\.\d{1,2})?$/.test(powerRechargeAmount.value) && /[1-9]/.test(powerRechargeAmount.value),
)
const displayPowerAmount = computed(() => powerRechargeAmount.value.replace(/^0+(?=\d)/, ''))

watch(canRechargePower, (allowed) => {
  if (!allowed) powerRechargeSheet.value = false
})

function openPowerRechargeSheet() {
  if (!canRechargePower.value) return
  const boundDevice = powerDevices.value.find((device) => device.room === power.value.room)
  powerRechargeRoomId.value = (boundDevice || powerDevices.value[0]).roomId
  powerRechargeAmount.value = ''
  powerRechargeSheet.value = true
}

function setPowerRechargeAmount(event) {
  const input = event.target
  const amount = input.value.trim()
  if (/^\d*(\.\d{0,2})?$/.test(amount)) {
    powerRechargeAmount.value = amount.startsWith('.') ? `0${amount}` : amount
  }
  input.value = powerRechargeAmount.value
}

function submitPowerRecharge() {
  if (canRechargePower.value && powerAmountValid.value && !power.value.recharging) {
    emit('action', 'power-recharge', { amount: displayPowerAmount.value, roomId: powerRechargeDevice.value.roomId })
  }
}

const checkinSheet = ref(false)
const checkin = computed(() => props.data.checkin || {})

const defaultBathRoom = computed(() => {
  const rooms = bath.value.bathrooms || []
  const def = bath.value.defaultCode
  return def ? rooms.find((r) => r.code === def) || null : null
})
const activeBathRoom = computed(() => {
  const rooms = bath.value.bathrooms || []
  if (!rooms.length) return null
  if (bath.value.selectedCode) {
    const hit = rooms.find((r) => r.code === bath.value.selectedCode)
    if (hit) return hit
  }
  return defaultBathRoom.value || null
})
const isUsingDefaultRoom = computed(
  () => !!activeBathRoom.value && activeBathRoom.value.code === bath.value.defaultCode,
)
const bathBadge = computed(() => {
  const b = bath.value
  if (b.busy) return { text: '查询中…', cls: 'muted' }
  if (b.activeOrder?.verificationCode) return { text: '有效码', cls: 'ok' }
  if (b.error) return { text: '需登录', cls: 'bad' }
  if (b.loaded && !b.defaultCode) return { text: '设默认', cls: 'muted' }
  if (b.loaded) return { text: '一键约码', cls: 'muted' }
  return { text: b.bound ? '点击约码' : '点击查看', cls: 'muted' }
})
function formatBathCode(code) {
  const clean = String(code || '').trim()
  if (clean.length === 6) return `${clean.slice(0, 3)} ${clean.slice(3)}`
  return clean
}
function openBathSheet() {
  bathRevokeConfirm.value = false
  bathRoomPickerOpen.value = false
  bathHistorySheet.value = false
  bathSheet.value = true
  if (!bath.value.loaded && !bath.value.busy) {
    emit('action', 'bath-refresh')
  } else if (bath.value.defaultCode && bath.value.selectedCode !== bath.value.defaultCode && !bath.value.activeOrder) {
    emit('action', 'bath-select-room', bath.value.defaultCode)
  }
}
function closeBathSheet() {
  bathHistorySheet.value = false
  bathRoomPickerOpen.value = false
  bathRevokeConfirm.value = false
  bathSheet.value = false
}
function pickDefaultBathRoom(code) {
  bathRoomPickerOpen.value = false
  emit('action', 'bath-set-default', code)
}
function pickOtherBathRoom(code) {
  bathRoomPickerOpen.value = false
  emit('action', 'bath-select-room', code)
}
function openBathFromCard() {
  cardSheet.value = false
  openBathSheet()
}
const checkinBadge = computed(() => {
  const c = checkin.value
  if (c.busy) return { text: '刷新中…', cls: 'muted' }
  if (c.hasQd || c.isZcgs) return { text: c.statusText || '已完成', cls: 'ok' }
  if (c.canSign) return { text: '可签到', cls: 'ok' }
  if (c.statusText) return { text: c.statusText, cls: 'muted' }
  if (c.error) return { text: '未连接', cls: 'bad' }
  return { text: c.bound ? '点击查询' : '点击查看', cls: 'muted' }
})
const checkinCqfsLabel = computed(() => {
  const v = checkin.value.cqfs
  if (v === '2') return '定位签到'
  if (v === '1') return '扫码签到'
  if (v === '3') return '手动签到'
  return v || '—'
})

function openCheckinSheet() {
  checkinSheet.value = true
  if (!checkin.value.loaded && !checkin.value.busy) {
    emit('action', 'checkin-refresh', true)
  }
}

watch(
  () => props.openCheckinHint,
  (v) => {
    if (v > 0) {
      checkinSheet.value = true
      emit('action', 'checkin-refresh', true)
    }
  },
  { immediate: true },
)

const recentUsage = computed(() => power.value.recentUsage || [])
const maxDailyKwh = computed(() =>
  Math.max(1, ...recentUsage.value.map((d) => Number(d.kwh) || 0)),
)
const powerDepleteDate = computed(() => {
  if (power.value.depleteDate) return power.value.depleteDate
  if (power.value.daysLeft === 0) return '今日'
  return ''
})

const chartMode = ref('bar')
const chartMenuOpen = ref(false)
const chartModeLabel = computed(() => (chartMode.value === 'line' ? '折线图' : '柱状图'))
const lineScroller = ref(null)
const lineViewportW = ref(320)
const selectedChartDate = ref('')

function pickChartMode(mode) {
  chartMode.value = mode
  chartMenuOpen.value = false
}

function localIsoToday() {
  const d = clockTime.value
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

function shiftIso(iso, deltaDays) {
  const [y, m, d] = iso.split('-').map(Number)
  const dt = new Date(y, m - 1, d)
  dt.setDate(dt.getDate() + deltaDays)
  const p = (n) => String(n).padStart(2, '0')
  return `${dt.getFullYear()}-${p(dt.getMonth() + 1)}-${p(dt.getDate())}`
}

const lineSeries = computed(() => {
  const map = new Map()
  for (const item of recentUsage.value) {
    if (item?.date != null) {
      const kwh = Number(item.kwh)
      if (Number.isFinite(kwh)) map.set(String(item.date), kwh)
    }
  }
  const yesterdayStr = shiftIso(localIsoToday(), -1)
  const dates = [...map.keys()].sort()
  const maxRecord = dates.length ? dates[dates.length - 1] : ''
  const endDate = maxRecord > yesterdayStr ? maxRecord : yesterdayStr
  const sevenStart = shiftIso(endDate, -6)
  const minRecord = dates.length ? dates[0] : ''
  const startDate = minRecord && minRecord < sevenStart ? minRecord : sevenStart

  const out = []
  let cur = startDate
  let guard = 0
  while (cur <= endDate && guard++ < 90) {
    out.push({
      date: cur,
      short: cur.slice(5),
      kwh: map.has(cur) ? map.get(cur) : null,
    })
    cur = shiftIso(cur, 1)
  }
  return out
})

const LINE_SVG_H = 160
const LINE_TOP_PAD = 24
const LINE_BASE_Y = 134
const LINE_LABEL_Y = 152

const lineColW = computed(() => Math.max(40, lineViewportW.value / 7))
const lineSvgW = computed(() => Math.max(lineViewportW.value, lineSeries.value.length * lineColW.value))
const lineMaxKwh = computed(() => Math.max(1, ...lineSeries.value.map((p) => p.kwh ?? 0)))

const linePoints = computed(() => {
  const cw = lineColW.value
  const max = lineMaxKwh.value
  const span = LINE_BASE_Y - LINE_TOP_PAD
  return lineSeries.value.map((pt, i) => ({
    ...pt,
    x: i * cw + cw / 2,
    y: pt.kwh != null ? LINE_BASE_Y - (pt.kwh / max) * span : null,
  }))
})

const lineSegments = computed(() => {
  const segs = []
  let cur = []
  for (const pt of linePoints.value) {
    if (pt.y != null) {
      cur.push(pt)
    } else if (cur.length) {
      segs.push(cur)
      cur = []
    }
  }
  if (cur.length) segs.push(cur)
  return segs.map((pts, idx) => {
    const linePath = pts.map((p, i) => `${i === 0 ? 'M' : 'L'}${p.x.toFixed(1)} ${p.y.toFixed(1)}`).join(' ')
    const first = pts[0]
    const last = pts[pts.length - 1]
    const areaPath =
      pts.length >= 2
        ? `${linePath} L${last.x.toFixed(1)} ${LINE_BASE_Y} L${first.x.toFixed(1)} ${LINE_BASE_Y} Z`
        : ''
    return { key: idx, linePath, areaPath }
  })
})

const selectedChartPoint = computed(() => {
  const pts = linePoints.value
  if (!pts.length) return null
  const hit = pts.find((p) => p.date === selectedChartDate.value)
  if (hit) return hit
  return [...pts].reverse().find((p) => p.kwh != null) || pts[pts.length - 1]
})

function selectChartPoint(pt) {
  selectedChartDate.value = pt.date
}

let lineObserver = null

function syncLineScroller() {
  const el = lineScroller.value
  if (!el) return
  if (el.clientWidth > 0) lineViewportW.value = el.clientWidth
  el.scrollLeft = el.scrollWidth
}

watch(
  [powerSheet, chartMode, () => lineSeries.value.length],
  ([open, mode]) => {
    if (!open) {
      chartMenuOpen.value = false
      lineObserver?.disconnect()
      lineObserver = null
      return
    }
    if (mode === 'line') {
      const latest = [...lineSeries.value].reverse().find((p) => p.kwh != null) || lineSeries.value[lineSeries.value.length - 1]
      if (latest) selectedChartDate.value = latest.date
      nextTick(() => {
        const el = lineScroller.value
        if (!el) return
        lineObserver?.disconnect()
        if (typeof ResizeObserver !== 'undefined') {
          lineObserver = new ResizeObserver(() => {
            if (el.clientWidth > 0) lineViewportW.value = el.clientWidth
          })
          lineObserver.observe(el)
        }
        syncLineScroller()
      })
    } else {
      lineObserver?.disconnect()
      lineObserver = null
    }
  },
)

onBeforeUnmount(() => {
  lineObserver?.disconnect()
  lineObserver = null
})

/* ---------------- 表盘 ---------------- */

/* 秒针不再自己开一个 setInterval：和状态判断共用上面那支心跳，
   否则"钟走到的位置"和"状态算到的时间"会在整分钟那一刻错开一帧。 */

const hands = computed(() => {
  const d = clockTime.value
  const m = d.getMinutes()
  const s = d.getSeconds()
  return {
    h: (d.getHours() % 12) * 30 + m * 0.5,
    m: m * 6,
    ms: m * 6 + s * 0.1,
    s: s * 6,
  }
})

const ARC_C = 2 * Math.PI * 86
const DIAL_R = 86
const RING_MIN = 720

/** 角度（12 点起、顺时针）→ 圆周上的点 */
function dialPoint(a, r = DIAL_R) {
  const rad = ((a - 90) * Math.PI) / 180
  return [100 + r * Math.cos(rad), 100 + r * Math.sin(rad)]
}

/** 一段圆弧；a1 允许越过 360（跨 12 点方向） */
function dialArc(a0, a1) {
  const [x0, y0] = dialPoint(a0)
  const [x1, y1] = dialPoint(a1)
  const large = a1 - a0 > 180 ? 1 : 0
  return `M${x0.toFixed(2)} ${y0.toFixed(2)} A${DIAL_R} ${DIAL_R} 0 ${large} 1 ${x1.toFixed(2)} ${y1.toFixed(2)}`
}

/**
 * 圆环上一段一个时段，位置就是它在表盘上的时段（一圈 12 小时）：
 * 已过完 → 不画；正在进行 → 从此刻画到结束，越走越短；还没开始 → 淡着预告。
 * 课是实线、考试是点线，两种情况都只取「今天」。
 */
const dialSegs = computed(() => {
  const t = now.value
  const items = [
    ...lessons.value.map((l) => ({
      key: `l-${l.course}-${l.startTime}`,
      startTime: l.startTime,
      endTime: l.endTime,
      color: `var(--c${courseTone(l.course)})`,
      exam: false,
    })),
    ...todayExams.value.map((e) => ({
      key: `e-${e.id || e.course}-${e.startTime}`,
      startTime: e.startTime,
      endTime: e.endTime,
      color: 'var(--danger)',
      exam: true,
    })),
  ]
  return items
    .map((it) => {
      const end = minutes(it.endTime)
      if (t >= end) return null
      const start = Math.max(minutes(it.startTime), t)
      const a0 = (start % RING_MIN) * 0.5
      let a1 = (end % RING_MIN) * 0.5
      if (a1 <= a0) a1 += 360
      return {
        key: it.key,
        d: dialArc(a0, a1),
        stroke: it.color,
        exam: it.exam,
        now: t >= minutes(it.startTime),
      }
    })
    .filter(Boolean)
})

/**
 * 圆环上的那段弧 = 当前这节课还剩多少。
 *
 * 起点在 12 点，长度按「剩余 / 整节」取，1 秒一跳往回缩；
 * 颜色跟着课程色，和上面时间轴里那一节是同一个色。
 * 没课在上的时候整段不画，只留一圈淡轨。
 */
const arc = computed(() => {
  const d = clockTime.value
  const t = d.getHours() * 60 + d.getMinutes() + d.getSeconds() / 60
  const l = lessons.value.find((x) => t >= minutes(x.startTime) && t < minutes(x.endTime))
  if (l) {
    const total = Math.max(1, minutes(l.endTime) - minutes(l.startTime))
    const frac = Math.max(0, Math.min(1, (minutes(l.endTime) - t) / total))
    return {
      dash: `${(frac * ARC_C).toFixed(1)} ${ARC_C.toFixed(1)}`,
      color: `var(--c${courseTone(l.course)})`,
      dim: false,
    }
  }
  // 没有课在上：给下一节画一整圈淡的，表盘不空着，也说明「还有一节没开始」
  const n = lessons.value.find((x) => minutes(x.startTime) > t)
  if (n) {
    return { dash: `${ARC_C.toFixed(1)} ${ARC_C.toFixed(1)}`, color: `var(--c${courseTone(n.course)})`, dim: true }
  }
  return null
})

/* ---------------- 课程状态 ---------------- */

const running = computed(
  () => lessons.value.find((l) => now.value >= minutes(l.startTime) && now.value < minutes(l.endTime)) || null,
)
const next = computed(() => {
  if (running.value) return null
  return lessons.value.find((l) => minutes(l.startTime) > now.value) || null
})
/** 今天的课已上完 / 今天没课：都算「此刻空闲」，展开看的是下次上课。 */
const free = computed(() => !running.value && !next.value)

const remainText = (endTime) => {
  const left = Math.max(0, minutes(endTime) - now.value)
  if (left <= 0) return '即将下课'
  if (left < 60) return `还剩 ${left} 分`
  const h = Math.floor(left / 60)
  const m = left % 60
  return m ? `还剩 ${h} 小时 ${m} 分` : `还剩 ${h} 小时`
}
const deltaText = (startTime) => {
  const diff = minutes(startTime) - now.value
  if (diff <= 0) return '即将开始'
  if (diff < 60) return `${diff} 分钟后`
  const h = Math.floor(diff / 60)
  const m = diff % 60
  return m ? `${h} 小时 ${m} 分后` : `${h} 小时后`
}

const headline = computed(() => {
  const r = running.value
  if (r) {
    return {
      title: `正在上课 · ${r.course}`,
      detail: `${r.startTime}–${r.endTime} · ${r.place || '地点待定'}`,
      badge: remainText(r.endTime),
    }
  }
  const n = next.value
  if (n) {
    return {
      title: `下一节 · ${n.course}`,
      detail: `${n.startTime}–${n.endTime} · ${n.place || '地点待定'}`,
      badge: deltaText(n.startTime),
    }
  }
  if (lessons.value.length) {
    const last = lessons.value.reduce((a, b) => (minutes(a.endTime) > minutes(b.endTime) ? a : b))
    return { title: '今天的课已上完', detail: `共 ${lessons.value.length} 节 · ${last.endTime} 放学`, badge: '' }
  }
  return { title: '今天没有课', detail: '', badge: '' }
})

/** 下次上课：扫的是全学期（原生 nextClassDay），只在本周里找会在周五下午就说「没有了」。 */
const nextDay = computed(() => {
  const nc = props.data.nextClass
  return nc && nc.lessons?.length ? { label: nc.label, lessons: nc.lessons } : null
})

const nextHint = computed(() => {
  const n = nextDay.value
  if (!n) return '本学期没有更晚的课了'
  const first = n.lessons[0]
  const more = n.lessons.length > 1 ? ` 等 ${n.lessons.length} 节` : ''
  return `${n.label} ${first.startTime} · ${first.course}${more}`
})

const accent = computed(() => {
  if (free.value) return 'var(--ink-3)'
  const l = running.value || next.value
  return `var(--c${courseTone(l.course)})`
})

/** FREE 四个字母用四个课程色，比一枚灰点更像「状态」本身。 */
const FREE = [1, 2, 3, 4]

/**
 * 展开区画哪一天。
 *
 * 有课在外 / 今天有考试 → 今天（带指针，带「已经走过」的白底）；
 * 今天的课上完或者今天没课 → 下次上课那天：同一根轨道、同一套色块，
 * 只是没有指针 —— 那是将来，还没"走过"。
 *
 * 这里以前走的是另一套版式（圆点串成一条竖线的旧时间轴），同一张卡点开一次一个样子：
 * 上课时是"轨道 + 色块"，下课后变回"圆点 + 竖线"。旧的那一套已经删掉，只留轨道。
 */
const panelDay = computed(() => {
  if (!free.value || todayExams.value.length) {
    return {
      label: '今天',
      isToday: true,
      lessons: lessons.value,
      exams: todayExams.value,
      count: lessons.value.length,
      examCount: todayExams.value.length,
    }
  }
  const n = nextDay.value
  if (!n) return null
  return {
    label: n.label,
    isToday: false,
    lessons: n.lessons,
    exams: [],
    count: n.lessons.length,
    examCount: 0,
  }
})

/* ---------------- 首卡：竖着的状态轴 ---------------- */

/**
 * 竖轴把一天画成一根竖向的轨道：07:00 在顶、19:00 在底。
 * 每节课一枚色块（位置=时段、高度=时长），一条指针横线跟着时间往下走，
 * 走过去的底色刷成纯白 —— 白的那一截就是「已经经过」。
 */
const AXIS_FROM = 7 * 60
const AXIS_TO = 19 * 60
const AXIS_SPAN = AXIS_TO - AXIS_FROM
/** 指针位置：和状态判断读同一个 now，不再从页头那串 HH:MM 反解。 */
const needleMin = computed(() => now.value)
const axisNow = computed(() => {
  const p = ((needleMin.value - AXIS_FROM) / AXIS_SPAN) * 100
  return Math.max(0, Math.min(100, p))
})

/** 指针只在 07:00–19:00 之间出现：区间外它贴在轨道两端，会被圆角裁成一小块黑疙瘩。 */
const axisInRange = computed(() => needleMin.value >= AXIS_FROM && needleMin.value <= AXIS_TO)

/**
 * 轴上一段 = 一个时段：课和当天的考试都进来，按开始时间排。
 * 位置按时段、高度按时长；考试画成红色斜纹，一眼分得出「这不是课」。
 *
 * 两件事得兜住：
 * 1. 考试撞课（同一天既有课又有考试）—— 轨道里并排分道，谁也不盖谁；
 * 2. 08:00 与 09:00 这种挨得太近的时段 —— 左侧的「开始 / 结束」两行会压字，
 *    往下挪到能看清为止（轨道仍按真实时间画，挪的只是文字）。
 */
const AXIS_RAIL = 26
const AXIS_PAD = 5
const AXIS_GAP = 2
/** 左侧「开始 / 结束」两行要占的像素高度（不随屏幕缩，字号是固定的） */
const AXIS_LABEL_PX = 40
/** 轨道最矮 / 最高。够高就一屏到底，挤不下就拉长 —— 允许排到 800 多像素 */
const AXIS_MIN_H = 232
const AXIS_MAX_H = 820

/** 原始时段：位置只跟时间有关，与轨道多高无关 */
const axisRaw = computed(() => {
  /** 时段 → 位置和高度。整段落在 19:00 之后的，贴着底边露一小截。 */
  const place = (startTime, endTime) => {
    const rawStart = minutes(startTime)
    const rawEnd = minutes(endTime)
    if (rawEnd <= AXIS_FROM) return null
    if (rawStart >= AXIS_TO) {
      return { top: 100 - (15 / AXIS_SPAN) * 100, h: (15 / AXIS_SPAN) * 100 }
    }
    const st = Math.max(AXIS_FROM, rawStart)
    const en = Math.min(AXIS_TO, rawEnd)
    return {
      top: ((st - AXIS_FROM) / AXIS_SPAN) * 100,
      h: Math.max(3.5, ((en - st) / AXIS_SPAN) * 100),
    }
  }

  const day = panelDay.value
  if (!day) return []

  const items = [
    ...day.lessons.map((l) => ({
      key: `l-${l.course}-${l.startTime}`,
      startTime: l.startTime,
      endTime: l.endTime,
      name: l.course,
      meta: [l.place, l.sectionLabel].filter(Boolean).join(' · ') || '地点待定',
      exam: false,
      fill: `var(--c${courseTone(l.course)})`,
      color: `var(--c${courseTone(l.course)})`,
    })),
    ...day.exams.map((e) => ({
      key: `e-${e.id || e.course}-${e.startTime}`,
      startTime: e.startTime,
      endTime: e.endTime,
      name: `考试 · ${e.course}`,
      meta: [e.place, e.seat].filter(Boolean).join(' · ') || '考场待定',
      exam: true,
      fill: 'repeating-linear-gradient(135deg, var(--danger) 0 3px, #fff 3px 5.5px)',
      color: 'var(--danger)',
    })),
  ]

  return items
    .map((it) => {
      const p = place(it.startTime, it.endTime)
      return p ? { ...it, startMin: minutes(it.startTime), endMin: minutes(it.endTime), ...p } : null
    })
    .filter(Boolean)
    .sort((a, b) => a.startMin - b.startMin)
})

/**
 * 轨道高度跟着内容走，不是写死的 224。
 *
 * 要让左侧两行时间互不压字，相邻两个时段的间距（百分比）乘上轨道高度，
 * 必须大于一行文字的高度 —— 于是最挤的那一对间距，就决定了这根轴该多长：
 * 一天只有零散几节课 → 一屏就够；08:00 连着 09:00 这种 → 轴自己拉长，字不叠。
 */
const axisHeight = computed(() => {
  const tops = axisRaw.value.map((s) => s.top)
  let h = AXIS_MIN_H
  for (let i = 1; i < tops.length; i += 1) {
    const d = tops[i] - tops[i - 1]
    if (d > 0.5) h = Math.max(h, (100 * AXIS_LABEL_PX) / d)
  }
  return Math.round(Math.min(h, AXIS_MAX_H))
})

/**
 * 轴上一段 = 一个时段：课和当天的考试都进来，按开始时间排。
 * 位置按时段、高度按时长；考试画成红色斜纹，一眼分得出「这不是课」。
 *
 * 考试撞课（同一天既有课又有考试）时，轨道里并排分道，谁也不盖谁。
 * 左侧的「开始 / 结束」两行如果还是挤（轴已经到最高了），才往下错开一点。
 */
const axisSegs = computed(() => {
  const H = axisHeight.value
  const list = axisRaw.value
  const gap = (AXIS_LABEL_PX / H) * 100

  // 分道：时间上叠在一起的并排放
  const lanes = []
  for (const it of list) {
    let lane = 0
    while (lanes[lane] && lanes[lane].some((iv) => it.startMin < iv.end && iv.start < it.endMin)) {
      lane += 1
    }
    ;(lanes[lane] ||= []).push({ start: it.startMin, end: it.endMin })
    it.lane = lane
  }
  const laneCount = Math.max(1, lanes.length)
  const laneW = (AXIS_RAIL - AXIS_PAD * 2 - AXIS_GAP * (laneCount - 1)) / laneCount

  // 将来的那一天没有"走过"这回事：全部是 todo，白底那一截和指针都不画
  const isToday = !!panelDay.value?.isToday
  const phase = (startTime, endTime) =>
    !isToday ? 'todo' : now.value >= minutes(endTime) ? 'done' : now.value >= minutes(startTime) ? 'now' : 'todo'

  let prevLabel = -Infinity
  return list.map((it) => {
    const top = it.top
    let labelTop = top
    if (labelTop - prevLabel < gap) labelTop = prevLabel + gap
    labelTop = Math.min(labelTop, 94)
    prevLabel = labelTop

    const x = AXIS_PAD + it.lane * (laneW + AXIS_GAP)
    return {
      ...it,
      cls: phase(it.startTime, it.endTime),
      time: it.startTime,
      end: it.endTime,
      top: `${top}%`,
      labelTop: `${labelTop}%`,
      style: {
        top: `${top}%`,
        height: `${it.h}%`,
        left: `${x}px`,
        right: `${AXIS_RAIL - x - laneW}px`,
        background: it.fill,
        color: it.color,
      },
    }
  })
})

const progress = computed(() => {
  const l = running.value
  if (!l) return 0
  const a = minutes(l.startTime)
  const b = minutes(l.endTime)
  return Math.max(2, Math.min(98, Math.round(((now.value - a) / Math.max(1, b - a)) * 100)))
})

/* ---------------- 其它卡 ---------------- */

const upcomingExams = computed(() => {
  const todayStr = String(today.value.date || '')
  return [...(props.data.exams || [])]
    .filter((e) => {
      if (!todayStr) return true
      const d = String(e.date || '')
      if (!d || d < todayStr) return false
      // 与原生 OverviewLogic.upcomingExams 一致：今天这场已过结束时刻就不再挂在概览
      if (d === todayStr && e.endTime && minutes(e.endTime) <= now.value) return false
      return true
    })
    .sort(
      (a, b) =>
        String(a.date).localeCompare(String(b.date)) ||
        minutes(a.startTime) - minutes(b.startTime) ||
        String(a.course).localeCompare(String(b.course)),
    )
    .slice(0, 3)
})

function daysLeft(iso) {
  const d = new Date(`${iso}T00:00:00`)
  const t = new Date(`${today.value.date}T00:00:00`)
  return Math.round((d - t) / 86400000)
}
function dayLabel(iso) {
  const n = daysLeft(iso)
  if (n <= 0) return '今天'
  if (n === 1) return '明天'
  return `${n} 天后`
}

/* 学期进度：每周一根竖条，高度 = 那周的课量 */
const loads = computed(() => props.data.weekLoads || [])
const maxLoad = computed(() => Math.max(1, ...loads.value))
const semesterPercent = computed(() => props.data.semesterPercent ?? 0)
const todayWeekNo = computed(() => Number(week.value.todayNo || week.value.no || 1))
const currentIndex = computed(() => Math.max(0, todayWeekNo.value - 1))

/* ---------------- 学期进度条手势 ---------------- */

/**
 * 一排小竖条 = 每周课量。手势照原生：单击不动、长按后横向拖动选周（只预览）、
 * 按住继续上滑超过阈值才进入目标周课表。拖动跨过一格震一下，像拨表针。
 *
 * 用 Pointer 事件而不是 Touch：
 *  - setPointerCapture 之后手指滑出这条 48px 高的条带仍能收到 move，位移不会半路丢；
 *  - WebView 长按容易触发选区/上下文菜单并补一个 touchcancel，把整段手势掐断；
 *  - 浏览器预览里用鼠标按住也能走同一套逻辑，方便核对。
 */
const CONFIRM_LIFT = 40
const ARM_LIFT = 12
const LONG_PRESS = 420
const SLOP = 12
const weekBars = ref(null)
const weekDragging = ref(false)
const weekArmed = ref(false)
const dragIndex = ref(-1)
let pressTimer = 0
let origin = { x: 0, y: 0, index: -1, id: -1 }

/**
 * 取真正的条带元素。
 *
 * `ref` 写在 `<template v-for>` 里面，Vue 会把它收集成数组（哪怕只有一份），
 * 直接当 DOM 用会在 getBoundingClientRect 上炸掉，长按手势因此整段失效。
 */
function stripEl() {
  const v = weekBars.value
  return Array.isArray(v) ? v[0] || null : v
}

function barIndexAt(clientX) {
  const el = stripEl()
  const n = loads.value.length
  if (!el || !n) return -1
  const box = el.getBoundingClientRect()
  if (!box.width) return -1
  return Math.max(0, Math.min(n - 1, Math.floor(((clientX - box.left) / box.width) * n)))
}

function weekDown(e) {
  if (!loads.value.length) return
  if (e.button !== undefined && e.button !== 0) return
  const index = barIndexAt(e.clientX)
  if (index < 0) return
  origin = { x: e.clientX, y: e.clientY, index, id: e.pointerId }
  weekDragging.value = false
  weekArmed.value = false
  dragIndex.value = index
  clearTimeout(pressTimer)
  // 抓住这只手指：往上推时早就不在条带上了，靠它继续收 move
  try {
    stripEl()?.setPointerCapture?.(e.pointerId)
  } catch (err) {
    // 老 WebView 不支持捕获，退回事件冒泡
  }
  pressTimer = window.setTimeout(() => {
    weekDragging.value = true
    dragIndex.value = index
    B.haptic('long')
  }, LONG_PRESS)
}

function weekMove(e) {
  if (e.pointerId !== origin.id) return
  if (!weekDragging.value) {
    // 还没到长按就先滑动 → 当作普通滚动，取消长按
    if (Math.abs(e.clientX - origin.x) > SLOP || Math.abs(e.clientY - origin.y) > SLOP) {
      clearTimeout(pressTimer)
    }
    return
  }
  // 进入拖动后由这一层接管：竖直上滑不再滚动页面
  if (e.cancelable) e.preventDefault()
  const lift = origin.y - e.clientY
  if (lift <= ARM_LIFT) {
    const next = barIndexAt(e.clientX)
    if (next >= 0 && next !== dragIndex.value) {
      dragIndex.value = next
      B.haptic('toggle')
    }
  }
  const armed = lift >= CONFIRM_LIFT
  if (armed && !weekArmed.value) B.haptic('long')
  weekArmed.value = armed
}

function weekEnd(e) {
  if (e && e.pointerId !== undefined && e.pointerId !== origin.id) return
  clearTimeout(pressTimer)
  const jumped = weekDragging.value && weekArmed.value && dragIndex.value >= 0
  const target = dragIndex.value
  const id = origin.id
  origin = { x: 0, y: 0, index: -1, id: -1 }
  weekDragging.value = false
  weekArmed.value = false
  dragIndex.value = -1
  if (id >= 0) {
    try {
      stripEl()?.releasePointerCapture?.(id)
    } catch (err) {
      // 已经自动释放
    }
  }
  if (jumped) emit('action', 'week-jump', target)
}

/* 这一周缩略网格：7 列 × 4 大节 */
const SLOTS = [
  [1, 2],
  [3, 4],
  [5, 6],
  [7, 12],
]
const miniWeek = computed(() =>
  SLOTS.map((range) =>
    days.value.map((d) => {
      const items = (d.lessons || []).filter((l) => {
        const s = Number(l.startSection || 0)
        return s >= range[0] && s <= range[1]
      })
      return {
        tone: items.length ? courseTone(items[0].course) : 0,
        count: items.length,
        today: d.isToday,
      }
    }),
  ),
)
const weekRange = computed(() => {
  const md = (iso) => (iso ? splitDate(iso).md : '')
  return [md(week.value.start), md(week.value.end)].filter(Boolean).join(' – ')
})
const weekLessons = computed(() => loads.value[currentIndex.value] ?? 0)
</script>

<template>
  <div class="wrap stack">
    <!-- 伪装状态栏已上移到 App.vue，五个页面共用，这里不再重复 -->

    <!-- 新装/完全退出且无缓存：引导直接登录或从 WebDAV 网盘恢复 -->
    <section v-if="showColdStart" class="card raised-lg">
      <div class="card-head">
        <h2 class="h3">欢迎使用洛理 Lite</h2>
        <span class="badge soft">未登录</span>
      </div>
      <p class="lesson-meta" style="margin: 0; line-height: 1.55">
        本机目前还没有课表、考试和成绩数据。你可以登录教务账号实时拉取，或先从 WebDAV 网盘恢复此前的数据与设置。
      </p>
      <div class="row" style="margin-top: 14px; gap: 10px; flex-wrap: wrap">
        <button v-ripple type="button" class="btn primary press" @click="$emit('action', 'login')">
          登录教务账号
        </button>
        <button v-ripple type="button" class="btn ghost press" @click="$emit('action', 'open-dav')">
          从 WebDAV 恢复
        </button>
      </div>
    </section>

    <template v-for="blk in renderBlocks" :key="blk.key">
      <!-- 课程状态：整页只有这一张用 large 影，它是首屏的主角 -->
      <section
        v-if="blk.kind === 'timeline'"
        class="card raised-lg tl-hero"
        :class="{ 'tl-running': !!running, 'tl-next': !running && !!next, 'tl-free': free }"
      >
        <div
          v-ripple
          class="row tl-hero-head"
          style="gap: 12px; align-items: center; cursor: pointer"
          @click="expanded = !expanded"
        >
          <div v-if="free" class="free-word">
            <i v-for="n in FREE" :key="n" :style="{ color: `var(--c${n})` }">{{ 'FREE'[n - 1] }}</i>
          </div>
          <span v-else class="tl-dot" :style="{ background: accent, opacity: running ? 1 : 0.55 }" />

          <div class="grow" style="min-width: 0">
            <div class="row" style="gap: 10px">
              <!-- grow：宽度由剩余空间决定（而不是内容），v-fit 才有稳定的"可容纳宽度"可量 -->
              <span v-fit class="lesson-name ellipsis grow" data-fit-min="0.75">{{ headline.title }}</span>
              <span
                v-if="headline.badge"
                v-fit
                class="tl-badge"
                data-fit-min="0.8"
                :style="{ color: accent }"
              >
                {{ headline.badge }}
              </span>
            </div>
            <div class="lesson-meta ellipsis" style="margin-top: 2px">
              {{ free ? nextHint : headline.detail }}
            </div>
          </div>

          <Icon
            name="chevron-down"
            :size="18"
            class="tl-caret"
            :style="{ transform: expanded ? 'rotate(180deg)' : 'none' }"
          />
        </div>

        <div v-if="running" class="bar inset" style="margin-top: 14px">
          <i :style="{ width: progress + '%' }" />
        </div>

        <!--
          展开：一根竖轨道画完整个区。
          今天是「今天」，今天的课上完了就是「下次上课」那天 —— 同一种版式，只是没有指针。
        -->
        <div v-if="expanded" class="tl-panel">
          <template v-if="panelDay">
            <div class="row between" style="margin-bottom: 10px">
              <span class="tl-panel-title">{{ panelDay.label }}</span>
              <span class="cap-3">
                {{ panelDay.count }} 节<template v-if="panelDay.examCount"> · {{ panelDay.examCount }} 场考试</template>
              </span>
            </div>
            <!--
              左：时间刻度；中：色块按时段排（高度=时长），白色那截是已经走过的；右：课名。
              当天的考试也占一段，红斜纹那截就是考试。
            -->
            <div class="axis" :style="{ height: `calc(${axisHeight}px * var(--scale))` }">
              <div class="axis-times">
                <div
                  v-for="seg in axisSegs"
                  :key="seg.key"
                  class="tl-time"
                  :class="seg.cls"
                  :style="{ top: seg.labelTop }"
                >
                  <b>{{ seg.time }}</b>
                  <span>{{ seg.end }}</span>
                </div>
              </div>

              <div class="axis-track">
                <i v-if="panelDay.isToday" class="axis-done" :style="{ height: axisNow + '%' }" />
                <i
                  v-for="seg in axisSegs"
                  :key="seg.key"
                  class="axis-seg"
                  :class="[seg.cls, { exam: seg.exam }]"
                  :style="seg.style"
                />
                <i v-if="panelDay.isToday && axisInRange" class="axis-needle" :style="{ top: axisNow + '%' }" />
              </div>

              <div class="axis-labels">
                <div
                  v-for="seg in axisSegs"
                  :key="seg.key"
                  class="axis-label"
                  :class="[seg.cls, { exam: seg.exam }]"
                  :style="{ top: seg.labelTop }"
                >
                  <span class="ellipsis">{{ seg.name }}</span>
                  <span class="cap-3 ellipsis">{{ seg.meta }}</span>
                </div>
              </div>
            </div>
          </template>

          <div v-else class="empty" style="padding: 18px 0 4px">本学期没有更晚的课了</div>
        </div>
      </section>

      <!-- 考试倒计时 -->
      <section v-else-if="blk.kind === 'exams' && upcomingExams.length" class="card raised exams-overview-card">
        <div class="card-head">
          <h2 class="h3">考试倒计时</h2>
          <span class="cap-3">{{ stats.examCount ?? upcomingExams.length }} 场</span>
        </div>

        <div class="list m3-seg-list">
          <div
            v-for="(e, i) in upcomingExams"
            :key="e.id || i"
            class="row m3-seg-item ov-exam-row"
            style="padding: 12px 0; align-items: flex-start"
          >
            <div class="exam-day" :class="{ soon: daysLeft(e.date) <= 3 }">
              <span class="tabular">{{ dayLabel(e.date) }}</span>
            </div>
            <div class="grow" style="min-width: 0">
              <div class="lesson-name ellipsis">{{ e.course }}</div>
              <div class="lesson-meta ellipsis">
                {{ splitDate(e.date).md }} {{ e.startTime }} – {{ e.endTime }} · {{ e.place || '待定' }}
              </div>
            </div>
          </div>
        </div>
      </section>

      <!--
        时钟 + 校园卡 + 寝室电费：当两者相邻（或只开启其中一个）时与左侧表盘组成 hero。
      -->
      <section v-else-if="blk.kind === 'hero-pair' || blk.kind === 'hero-single'" class="hero">
        <div class="hero-clock">
          <svg v-if="isM3e" class="hero-dial hero-dial--m3" viewBox="0 0 200 200" aria-hidden="true">
            <defs>
              <g id="m3-dial-numerals">
                <g transform="translate(64 18) rotate(-7 36 30)">
                  <path d="M 11 1 L 28 1 L 28 59 L 11 59 L 11 19 L 3.5 23.5 L 0 11.5 Z" />
                  <path d="M 32 18 C 33 6, 41 0, 52 0 C 65 0, 73 7, 73 19 C 73 28, 66 35, 51 45 L 73 45 L 73 59 L 31 59 L 31 47 C 46 35, 56 27, 56 19 C 56 15, 53 13, 50 13 C 46 13, 44 16, 43 20 Z" />
                </g>
                <g transform="translate(134 67) rotate(9 24 33)">
                  <path d="M 4 15 C 7 5, 15 0, 26 0 C 39 0, 47 7, 47 18 C 47 25, 42 30, 35 32 C 43 34, 49 40, 49 49 C 49 59, 40 66, 25 66 C 12 66, 4 60, 1 50 L 15 45 C 17 50, 20 52, 25 52 C 30 52, 33 49, 33 45 C 33 40, 29 38, 22 38 L 16 38 L 16 26 L 22 26 C 28 26, 31 23, 31 19 C 31 15, 28 13, 24 13 C 20 13, 18 15, 16 19 Z" />
                </g>
                <g transform="translate(76 121) rotate(3 24 34)">
                  <path fill-rule="evenodd" d="M 27 0 L 40 7 L 28 24 C 41 25, 49 34, 49 46 C 49 59, 39 67, 24.5 67 C 10 67, 0 58, 0 44 C 0 34, 5 25, 12 16 Z M 24.5 39 A 6.8 6.8 0 1 0 24.5 52.6 A 6.8 6.8 0 1 0 24.5 39 Z" />
                </g>
                <g transform="translate(18 67) rotate(190 24.5 33.5)">
                  <path fill-rule="evenodd" d="M 27 0 L 40 7 L 28 24 C 41 25, 49 34, 49 46 C 49 59, 39 67, 24.5 67 C 10 67, 0 58, 0 44 C 0 34, 5 25, 12 16 Z M 24.5 39 A 6.8 6.8 0 1 0 24.5 52.6 A 6.8 6.8 0 1 0 24.5 39 Z" />
                </g>
              </g>
            </defs>

            <circle class="m3-dial-face-base" cx="100" cy="100" r="98" />
            <circle class="m3-dial-face-tint" cx="100" cy="100" r="98" />

            <use href="#m3-dial-numerals" class="m3-dial-nums-base" />
            <use href="#m3-dial-numerals" class="m3-dial-nums-tint" />

            <line
              class="m3-dial-hand m3-dial-hour"
              x1="100"
              y1="100"
              x2="100"
              y2="58"
              :transform="`rotate(${hands.h} 100 100)`"
            />
            <line
              class="m3-dial-hand m3-dial-min"
              x1="100"
              y1="100"
              x2="100"
              y2="31"
              :transform="`rotate(${hands.ms} 100 100)`"
            />
            <line
              class="m3-dial-hand m3-dial-sec"
              x1="100"
              y1="100"
              x2="100"
              y2="27"
              :transform="`rotate(${hands.s} 100 100)`"
            />
            <circle class="m3-dial-dot" cx="100" cy="100" r="3.8" />
          </svg>

          <svg v-else class="hero-dial" viewBox="0 0 200 200" aria-hidden="true">
            <circle class="dial-track" cx="100" cy="100" r="86" />
            <path
              v-for="seg in dialSegs"
              :key="seg.key"
              class="dial-seg"
              :class="{ now: seg.now, exam: seg.exam }"
              :d="seg.d"
              :style="{ stroke: seg.stroke, color: seg.stroke }"
            />
            <g class="dial-bloom" :class="{ on: !!running }">
              <text x="100" y="48" text-anchor="middle">12</text>
              <text x="162" y="106" text-anchor="middle">3</text>
              <text x="100" y="162" text-anchor="middle">6</text>
              <text x="38" y="106" text-anchor="middle">9</text>
            </g>
            <g class="dial-glow" :class="{ on: !!running }">
              <text x="100" y="48" text-anchor="middle">12</text>
              <text x="162" y="106" text-anchor="middle">3</text>
              <text x="100" y="162" text-anchor="middle">6</text>
              <text x="38" y="106" text-anchor="middle">9</text>
            </g>
            <g class="dial-nums">
              <text class="dial-num" x="100" y="48" text-anchor="middle">12</text>
              <text class="dial-num" x="162" y="106" text-anchor="middle">3</text>
              <text class="dial-num" x="100" y="162" text-anchor="middle">6</text>
              <text class="dial-num" x="38" y="106" text-anchor="middle">9</text>
            </g>

            <line class="dial-hand dial-hour" x1="100" y1="100" x2="100" y2="66" :transform="`rotate(${hands.h} 100 100)`" />
            <line class="dial-hand dial-min" x1="100" y1="100" x2="100" y2="50" :transform="`rotate(${hands.m} 100 100)`" />
            <circle class="dial-dot" cx="100" cy="100" r="3.4" />
          </svg>
        </div>

        <div class="hero-side" :class="{ 'hero-side--single': blk.kind === 'hero-single' }">
          <template v-for="sideId in blk.kind === 'hero-pair' ? blk.order : [blk.item]" :key="sideId">
            <div
              v-if="sideId === 'card'"
              v-ripple
              class="hero-card hero-card--card press"
              :class="{ 'hero-card--compact': blk.kind === 'hero-pair' }"
              role="button"
              tabindex="0"
              @click="cardSheet = true"
            >
              <template v-if="blk.kind === 'hero-pair'">
                <div class="hero-card-top">
                  <span class="hero-tag">校园卡</span>
                  <span v-if="card.error && !card.bound" class="hero-warn" :title="card.error">需登录</span>
                  <span v-else-if="card.cardNo" class="hero-dim ellipsis">{{ card.cardNo }}</span>
                </div>
                <b v-fit class="hero-bal tabular" data-fit-min="0.6">
                  {{ card.hasBalance ? `¥${card.balance}` : '未登录' }}
                </b>
              </template>
              <template v-else>
                <div class="power-card-rows">
                  <div class="power-card-row">
                    <span class="power-card-label">校园卡余额</span>
                    <span class="power-card-right">
                      <span class="power-card-val tabular">{{ card.hasBalance ? `¥${card.balance}` : '未登录' }}</span>
                    </span>
                  </div>
                  <div class="power-card-row">
                    <span class="power-card-label">卡号</span>
                    <span class="power-card-label ellipsis">{{ card.cardNo || '点击登录绑定' }}</span>
                  </div>
                  <div class="power-card-row">
                    <span class="power-card-label">{{ card.error && !card.bound ? '账户状态' : '有效期' }}</span>
                    <span v-if="card.error && !card.bound" class="hero-warn" :title="card.error">需重新登录</span>
                    <span v-else class="power-card-label tabular">{{ card.validUntil || '—' }}</span>
                  </div>
                </div>
                <div class="power-card-foot">
                  <span class="power-card-label">点击查看详情与用水码</span>
                  <Icon name="chevron-right" :size="14" style="opacity: 0.78" />
                </div>
              </template>
            </div>

            <div
              v-else
              v-ripple
              class="hero-card hero-card--power press"
              :class="{ low: isLowPower, 'hero-card--compact': blk.kind === 'hero-pair' }"
              role="button"
              tabindex="0"
              @click="powerSheet = true"
            >
              <template v-if="blk.kind === 'hero-pair'">
                <div class="hero-card-top">
                  <span class="hero-tag">寝室电费</span>
                  <span v-if="power.error" class="hero-warn" :title="power.error">需登录</span>
                  <span v-else-if="powerDepleteDate" class="hero-dim">{{ powerDepleteDate }}用完</span>
                </div>
                <div class="hero-power-pair">
                  <b v-fit class="hero-bal tabular" data-fit-min="0.6">{{ power.kwh || '—' }}<span v-if="power.kwh" class="hero-unit"> 度</span></b>
                  <span v-if="power.money" class="hero-dim tabular">¥{{ power.money }}</span>
                </div>
              </template>
              <template v-else>
                <div class="power-card-rows">
                  <div class="power-card-row">
                    <span class="power-card-label">寝室电费</span>
                    <span class="power-card-right">
                      <span class="power-card-val tabular">{{ power.kwh || '—' }}</span>
                      <span v-if="power.kwh" class="power-card-unit">度</span>
                    </span>
                  </div>
                  <div class="power-card-row">
                    <span class="power-card-label ellipsis">{{ power.room || '未读取' }}</span>
                    <span class="power-card-right">
                      <span class="power-card-val tabular">{{ power.money || '—' }}</span>
                      <span v-if="power.money" class="power-card-unit">元</span>
                    </span>
                  </div>
                  <div class="power-card-row">
                    <span class="power-card-label">{{ power.error ? '账户状态' : '预计用完' }}</span>
                    <span v-if="power.error" class="hero-warn" :title="power.error">需重新登录</span>
                    <span v-else class="power-card-right">
                      <span v-if="powerDepleteDate" class="power-card-val tabular">{{ powerDepleteDate }}</span>
                      <span v-else class="power-card-unit">暂无估算</span>
                    </span>
                  </div>
                </div>
                <div class="power-card-foot">
                  <span class="power-card-label">点击卡片查看更多</span>
                  <Icon name="chevron-right" :size="14" style="opacity: 0.78" />
                </div>
              </template>
            </div>
          </template>
        </div>
      </section>

      <!-- 独立校园卡整行卡片（若与电费被用户拆开） -->
      <section v-else-if="blk.kind === 'card'" class="card raised" style="padding: 13px 15px">
        <div v-ripple class="row between press" style="gap: 12px; cursor: pointer" role="button" tabindex="0" @click="cardSheet = true">
          <div class="icon-box inset-sm tint-blue"><Icon name="wallet" :size="18" /></div>
          <div class="grow" style="min-width: 0">
            <div class="lesson-name">校园卡余额</div>
            <div class="lesson-meta ellipsis">{{ card.cardNo || '点击绑定校园卡' }}</div>
          </div>
          <span class="num" style="font-size: var(--t-lg)">{{ card.hasBalance ? `¥${card.balance}` : '未登录' }}</span>
          <Icon name="chevron-right" :size="17" style="color: var(--ink-3)" />
        </div>
      </section>

      <!-- 独立寝室电费整行卡片（若与校园卡被用户拆开） -->
      <section v-else-if="blk.kind === 'grades'" class="card raised" :class="{ 'low-power-card': isLowPower }" style="padding: 13px 15px">
        <div v-ripple class="row between press" style="gap: 12px; cursor: pointer" role="button" tabindex="0" @click="powerSheet = true">
          <div class="icon-box inset-sm tint-amber"><Icon name="clock" :size="18" /></div>
          <div class="grow" style="min-width: 0">
            <div class="lesson-name">寝室电费</div>
            <div class="lesson-meta ellipsis">
              {{ power.room || '未读取' }}{{ powerDepleteDate ? ` · 预计 ${powerDepleteDate} 用完` : '' }}
            </div>
          </div>
          <span class="num" :style="{ fontSize: 'var(--t-lg)', color: isLowPower ? 'var(--danger)' : '' }">
            {{ power.kwh ? `${power.kwh} 度` : '—' }}
          </span>
          <Icon name="chevron-right" :size="17" style="color: var(--ink-3)" />
        </div>
      </section>

      <!-- 澡堂用水码 + 智能查寝 并排双卡 -->
      <section v-else-if="blk.kind === 'tools-pair'" class="campus-tools-grid">
        <template v-for="toolId in blk.order" :key="toolId">
          <div
            v-if="toolId === 'bath'"
            v-ripple
            class="card raised tool-tile press"
            role="button"
            tabindex="0"
            @click="openBathSheet"
          >
            <div class="row between" style="gap: 6px">
              <div class="icon-box inset-sm tint-blue" style="width: 30px; height: 30px"><Icon name="droplet" :size="16" /></div>
              <span class="status-line" :class="bathBadge.cls" style="font-size: 11px">{{ bathBadge.text }}</span>
            </div>
            <div class="tool-tile-body">
              <div class="lesson-name ellipsis">澡堂用水码</div>
              <div v-if="bath.activeOrder?.verificationCode" class="bath-tile-code tabular">
                {{ formatBathCode(bath.activeOrder.verificationCode) }}
              </div>
              <div class="lesson-meta ellipsis">
                {{
                  bath.activeOrder?.bathroomName ||
                  (defaultBathRoom ? `${defaultBathRoom.name} · 一键约码` : '点击选择默认浴室')
                }}
              </div>
            </div>
          </div>

          <div
            v-else
            v-ripple
            class="card raised tool-tile press"
            role="button"
            tabindex="0"
            @click="openCheckinSheet"
          >
            <div class="row between" style="gap: 6px">
              <div class="icon-box inset-sm tint-teal" style="width: 30px; height: 30px"><Icon name="pin" :size="16" /></div>
              <span class="status-line" :class="checkinBadge.cls" style="font-size: 11px">{{ checkinBadge.text }}</span>
            </div>
            <div class="tool-tile-body">
              <div class="lesson-name ellipsis">智能查寝</div>
              <div class="lesson-meta ellipsis">
                {{
                  checkin.kqrq
                    ? `${checkin.kqrq}${checkin.qdsj ? ` · ${checkin.qdsj}` : ''}`
                    : '考勤日与定位签到'
                }}
              </div>
            </div>
          </div>
        </template>
      </section>

      <!-- 独立澡堂用水码卡片 -->
      <section v-else-if="blk.kind === 'bath'" class="card raised" style="padding: 12px 14px">
        <div
          v-ripple
          class="row between press"
          style="gap: 12px; cursor: pointer"
          role="button"
          tabindex="0"
          @click="openBathSheet"
        >
          <div class="icon-box inset-sm tint-blue">
            <Icon name="droplet" :size="18" />
          </div>
          <div class="grow" style="min-width: 0">
            <div class="lesson-name">澡堂用水码</div>
            <div class="lesson-meta ellipsis">
              <template v-if="bath.activeOrder?.verificationCode">
                {{ bath.activeOrder.bathroomName }}
              </template>
              <template v-else-if="defaultBathRoom">
                默认：{{ defaultBathRoom.name }} · 点击一键预约
              </template>
              <template v-else>点击选择默认浴室并预约</template>
            </div>
          </div>
          <span v-if="bath.activeOrder?.verificationCode" class="num" style="font-size: var(--t-xl); color: var(--primary)">
            {{ formatBathCode(bath.activeOrder.verificationCode) }}
          </span>
          <span v-else class="status-line" :class="bathBadge.cls">{{ bathBadge.text }}</span>
          <Icon name="chevron-right" :size="17" style="color: var(--ink-3)" />
        </div>
      </section>

      <!-- 独立智能查寝卡片 -->
      <section v-else-if="blk.kind === 'checkin'" class="card raised" style="padding: 12px 14px">
        <div
          v-ripple
          class="row between press"
          style="gap: 12px; cursor: pointer"
          role="button"
          tabindex="0"
          @click="openCheckinSheet"
        >
          <div class="icon-box inset-sm tint-teal">
            <Icon name="pin" :size="18" />
          </div>
          <div class="grow" style="min-width: 0">
            <div class="lesson-name">智能查寝</div>
            <div class="lesson-meta ellipsis">
              {{
                checkin.kqrq
                  ? `${checkin.kqrq}${checkin.qdsj ? ` · ${checkin.qdsj}` : ''}`
                  : '点击查询考勤日与定位签到'
              }}
            </div>
          </div>
          <span class="status-line" :class="checkinBadge.cls">{{ checkinBadge.text }}</span>
          <Icon name="chevron-right" :size="17" style="color: var(--ink-3)" />
        </div>
      </section>

      <!-- 学期进度：本周的课量画成一根竖条，右上角是学期代号 -->
      <section v-else-if="blk.kind === 'semester'" class="card raised semester-card">
        <div class="row between" style="position: relative; z-index: 1">
          <div class="row" style="gap: 10px">
            <span class="sem-week">第 {{ weekDragging ? dragIndex + 1 : todayWeekNo }} 周</span>
            <span v-if="weekLessons || weekDragging" class="cap">
              {{ weekDragging ? loads[dragIndex] || 0 : weekLessons }} 节
            </span>
          </div>
          <span v-if="weekDragging" class="cap-3 sem-hint" :class="{ on: weekArmed }">
            {{ weekArmed ? '松手跳转' : '上滑跳转' }}
          </span>
          <span v-else class="cap-3">{{ week.termCode || week.termLabel }}</span>
        </div>

        <div
          ref="weekBars"
          class="week-bars"
          @pointerdown="weekDown"
          @pointermove="weekMove"
          @pointerup="weekEnd"
          @pointercancel="weekEnd"
          @contextmenu.prevent
        >
          <i
            v-for="(n, i) in loads"
            :key="i"
            :class="{ cur: i === currentIndex, past: i < currentIndex, drag: weekDragging && i === dragIndex }"
            :style="{ height: Math.max(5, Math.round((n / maxLoad) * 44)) + 'px' }"
          />
        </div>

        <!--
          脚注只占左边一行：右下角留给那枚大号百分比水印。
          原来「N 周」也贴在右下角，正好压在「N%」的最后一笔上，两个数都读不清。
        -->
        <div class="sem-foot">
          <span class="cap-3">{{ weekRange }}</span>
          <span v-if="loads.length" class="cap-3">· 共 {{ loads.length }} 周</span>
        </div>

        <div class="semester-mark">{{ semesterPercent }}%</div>
      </section>

      <!-- 这一周：7 列 × 4 大节的缩略课表，和课表页一一对应 -->
      <section v-else-if="blk.kind === 'week'" class="card raised">
        <div class="card-head">
          <h2 class="h3">这一周</h2>
          <span class="cap-3">{{ weekRange }}</span>
        </div>

        <div class="mini-week">
          <div class="mini-row mini-head">
            <span v-for="(d, i) in days" :key="i" :class="{ on: d.isToday }">{{ d.label }}</span>
          </div>
          <div v-for="(row, ri) in miniWeek" :key="ri" class="mini-row">
            <span
              v-for="(c, ci) in row"
              :key="ci"
              class="mini-cell"
              :class="{ today: c.today, blank: !c.count, filled: c.count > 0 }"
              :style="c.count ? { background: `var(--c${c.tone})` } : null"
            >{{ c.count > 1 ? '＋' : '' }}</span>
          </div>
        </div>
      </section>
    </template>

    <Sheet
      v-if="powerSheet"
      sheet-class="power-sheet"
      title="寝室电费与用电明细"
      :subtitle="[power.building, power.room].filter(Boolean).join(' · ') || '尚未绑定寝室电费'"
      @close="powerSheet = false"
    >
      <div class="list m3-seg-list" style="margin-bottom: 10px">
        <div class="list-row m3-seg-item">
          <div class="grow">
            <div class="lesson-name">剩余电量</div>
            <div v-if="power.money" class="lesson-meta">剩余金额 ¥{{ power.money }}</div>
          </div>
          <span v-if="isLowPower" class="hero-warn" style="margin-right: 8px">不足 10 度</span>
          <span class="num" :style="{ fontSize: 'var(--t-lg)', color: isLowPower ? 'var(--danger)' : '' }">
            {{ power.kwh ? `${power.kwh} 度` : '—' }}
          </span>
        </div>
        <div v-if="power.forecastText || canRechargePower" class="list-row m3-seg-item">
          <div class="grow">
            <div class="lesson-name">消耗估算</div>
            <div class="lesson-meta">{{ power.forecastText || '暂无足够历史数据' }}</div>
          </div>
          <button
            v-if="canRechargePower"
            v-ripple
            type="button"
            class="btn primary press power-recharge-button"
            @click="openPowerRechargeSheet"
          >
            充值
          </button>
        </div>
      </div>

      <div class="row between" style="margin: 6px 0 8px">
        <span class="group-label" style="margin: 0">近期每日耗电量</span>
        <button
          v-ripple
          type="button"
          class="btn ghost press"
          style="height: 30px"
          :disabled="power.busy"
          @click="$emit('action', 'power-refresh')"
        >
          {{ power.busy ? '刷新中…' : '刷新电费' }}
        </button>
      </div>

      <div class="power-chart-select-wrap">
        <button
          v-ripple
          type="button"
          class="power-chart-picker inset-sm press"
          :aria-expanded="chartMenuOpen"
          @click="chartMenuOpen = !chartMenuOpen"
        >
          <span class="power-chart-picker-label">图表样式</span>
          <span class="power-chart-picker-val">{{ chartModeLabel }}</span>
          <Icon :name="chartMenuOpen ? 'chevron-up' : 'chevron-down'" :size="16" />
        </button>

        <div v-if="chartMenuOpen" class="power-chart-menu" role="listbox">
          <button
            v-ripple
            type="button"
            class="power-chart-opt press"
            :class="{ on: chartMode === 'bar' }"
            @click="pickChartMode('bar')"
          >
            <span class="grow">柱状图</span>
            <Icon v-if="chartMode === 'bar'" name="check" :size="16" />
          </button>
          <button
            v-ripple
            type="button"
            class="power-chart-opt press"
            :class="{ on: chartMode === 'line' }"
            @click="pickChartMode('line')"
          >
            <span class="grow">折线图</span>
            <Icon v-if="chartMode === 'line'" name="check" :size="16" />
          </button>
        </div>
      </div>

      <div class="power-chart-stage" @click="chartMenuOpen = false">
        <template v-if="chartMode === 'bar'">
          <div v-if="recentUsage.length" class="power-bar-scroll">
            <div class="list m3-seg-list">
              <div v-for="item in recentUsage" :key="item.date" class="list-row m3-seg-item power-bar-row">
                <span class="tabular power-bar-date">{{ item.date }}</span>
                <div class="bar inset grow">
                  <i :style="{ width: `${Math.min(100, Math.round((item.kwh / maxDailyKwh) * 100))}%` }" />
                </div>
                <span class="tabular power-bar-val">{{ Number(item.kwh).toFixed(2) }} 度</span>
              </div>
            </div>
          </div>
          <div v-else class="power-chart-empty">
            <p class="cap-3" style="margin: 0; line-height: 1.55; text-align: center">
              暂无每日用电明细，点右上角「刷新电费」即可从智慧用电同步历史日用量。
            </p>
          </div>
        </template>

        <div v-else class="power-line-box">
          <div class="power-line-readout">
            <span v-if="selectedChartPoint" class="tabular power-line-readout-val">
              {{ selectedChartPoint.date }} ·
              {{ selectedChartPoint.kwh != null ? `${Number(selectedChartPoint.kwh).toFixed(2)} 度` : '暂无记录' }}
            </span>
            <span class="cap-3">
              {{ lineSeries.length > 7 ? '左右滑动 · 点击查看用量' : '点击折线查看用量' }}
            </span>
          </div>

          <div ref="lineScroller" class="power-line-scroll">
            <svg
              class="power-line-svg"
              :width="lineSvgW"
              :height="LINE_SVG_H"
              :viewBox="`0 0 ${lineSvgW} ${LINE_SVG_H}`"
            >
              <defs>
                <linearGradient id="power-line-grad" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%" stop-color="currentColor" stop-opacity="0.22" />
                  <stop offset="100%" stop-color="currentColor" stop-opacity="0" />
                </linearGradient>
              </defs>

              <line
                class="power-line-axis"
                x1="0"
                :y1="LINE_BASE_Y"
                :x2="lineSvgW"
                :y2="LINE_BASE_Y"
              />

              <template v-for="seg in lineSegments" :key="seg.key">
                <path v-if="seg.areaPath" :d="seg.areaPath" fill="url(#power-line-grad)" />
                <path
                  class="power-line-stroke"
                  fill="none"
                  :d="seg.linePath"
                />
              </template>

              <template v-for="pt in linePoints" :key="pt.date">
                <line
                  v-if="selectedChartPoint && selectedChartPoint.date === pt.date"
                  class="power-line-guide"
                  :x1="pt.x"
                  :y1="LINE_TOP_PAD - 4"
                  :x2="pt.x"
                  :y2="LINE_BASE_Y"
                />

                <circle
                  v-if="pt.y != null"
                  class="power-line-dot"
                  :class="{ on: selectedChartPoint && selectedChartPoint.date === pt.date }"
                  :cx="pt.x"
                  :cy="pt.y"
                  :r="selectedChartPoint && selectedChartPoint.date === pt.date ? 5 : 3.4"
                />

                <g
                  v-if="selectedChartPoint && selectedChartPoint.date === pt.date && pt.y != null"
                  class="power-line-tip"
                >
                  <text
                    :x="Math.max(24, Math.min(lineSvgW - 24, pt.x))"
                    :y="Math.max(13, pt.y - 10)"
                    text-anchor="middle"
                  >
                    {{ Number(pt.kwh).toFixed(2) }}度
                  </text>
                </g>

                <text
                  class="power-line-date tabular"
                  :class="{ on: selectedChartPoint && selectedChartPoint.date === pt.date }"
                  :x="pt.x"
                  :y="LINE_LABEL_Y"
                  text-anchor="middle"
                >
                  {{ pt.short }}
                </text>

                <rect
                  :x="pt.x - lineColW / 2"
                  y="0"
                  :width="lineColW"
                  :height="LINE_SVG_H"
                  fill="transparent"
                  style="cursor: pointer"
                  @click.stop="selectChartPoint(pt)"
                />
              </template>
            </svg>
          </div>
        </div>
      </div>
    </Sheet>

    <Sheet v-if="powerRechargeSheet && canRechargePower" title="寝室电费充值" @close="powerRechargeSheet = false">
      <div class="form">
        <div class="list m3-seg-list power-recharge-details">
          <div class="list-row m3-seg-item">
            <div class="grow">
              <div class="lesson-name">绑定房间</div>
              <div class="lesson-meta">{{ powerRechargeDevice.buildName || power.building }}</div>
            </div>
            <span class="cap-3 power-recharge-room">
              {{ powerRechargeDevice.device || powerRechargeDevice.room || power.room }}
            </span>
          </div>
          <div class="list-row m3-seg-item">
            <span class="lesson-name grow">剩余电量</span>
            <span class="num tabular">{{ powerRechargeKwh ? `${powerRechargeKwh} 度` : '—' }}</span>
          </div>
        </div>
        <div v-if="powerDevices.length > 1" class="power-device-chips" role="group" aria-label="选择充值设备">
          <button
            v-for="device in powerDevices"
            :key="device.roomId"
            v-ripple
            type="button"
            class="chip raised-sm press"
            :class="{ on: device.roomId === powerRechargeDevice.roomId }"
            :aria-pressed="device.roomId === powerRechargeDevice.roomId"
            :disabled="power.recharging"
            @click="powerRechargeRoomId = device.roomId"
          >
            {{ device.device || device.room || device.roomId }}
          </button>
        </div>
        <div class="power-recharge-presets" role="group" aria-label="快捷金额">
          <button
            v-for="preset in rechargePresets"
            :key="preset"
            v-ripple
            type="button"
            class="chip raised-sm press"
            :class="{ on: displayPowerAmount === String(preset) }"
            :aria-pressed="displayPowerAmount === String(preset)"
            :disabled="power.recharging"
            @click="powerRechargeAmount = String(preset)"
          >
            ¥{{ preset }}
          </button>
        </div>
        <label class="field">
          <span class="field-label">充值金额（元）</span>
          <input
            class="field-input inset tabular"
            type="text"
            inputmode="decimal"
            :value="powerRechargeAmount"
            :aria-invalid="!powerAmountValid"
            :aria-describedby="!powerAmountValid ? 'power-recharge-amount-error' : undefined"
            :disabled="power.recharging"
            @input="setPowerRechargeAmount"
          />
        </label>
        <p v-if="!powerAmountValid" id="power-recharge-amount-error" class="form-error" role="alert">
          {{ powerRechargeAmount ? '充值金额须大于 0 元，最多保留两位小数' : '请输入充值金额' }}
        </p>
        <p v-if="power.rechargeError" class="form-error" role="alert">{{ power.rechargeError }}</p>
      </div>
      <template #foot>
        <button
          v-ripple
          type="button"
          class="btn primary block press"
          :disabled="!powerAmountValid || power.recharging"
          @click="submitPowerRecharge"
        >
          {{ power.recharging ? '正在跳转支付…' : `去支付 ¥${displayPowerAmount || '—'}` }}
        </button>
      </template>
    </Sheet>

    <Sheet
      v-if="checkinSheet"
      title="智能查寝"
      :subtitle="checkin.kqrq ? `考勤日期 ${checkin.kqrq}` : '智慧学工 · 真实定位签到'"
      @close="checkinSheet = false"
    >
      <div class="list m3-seg-list" style="margin-bottom: 12px">
        <div class="list-row m3-seg-item">
          <div class="grow">
            <div class="lesson-name">当前状态</div>
            <div class="lesson-meta">
              {{ checkin.message || checkin.error || '点击下方刷新获取今晚查寝状态' }}
            </div>
          </div>
          <span class="status-line" :class="checkinBadge.cls">{{ checkinBadge.text }}</span>
        </div>

        <div v-if="checkin.loaded" class="list-row m3-seg-item">
          <div class="grow">
            <div class="lesson-name">考勤规则</div>
            <div class="lesson-meta">
              考勤日：{{ checkin.inDate ? '是' : '否' }} · 时段：{{ checkin.inTime ? '进行中' : '未开始/已结束' }} · 方式：{{ checkinCqfsLabel }}
            </div>
          </div>
        </div>

        <div v-if="checkin.loaded" class="list-row m3-seg-item">
          <div class="grow">
            <div class="lesson-name">人员与归宿</div>
            <div class="lesson-meta">
              名单：{{ checkin.isCqmd ? '在名单内' : '不在名单' }} · 请假：{{ checkin.isQj ? '是' : '否' }} · 正常归宿：{{ checkin.isZcgs ? '是' : '否' }}
            </div>
          </div>
        </div>

        <div class="list-row m3-seg-item">
          <div class="grow">
            <div class="lesson-name">实时定位</div>
            <div class="lesson-meta">
              <template v-if="checkin.distanceMeters != null">
                距「{{ checkin.nearestName || '最近签到点' }}」约 {{ checkin.distanceMeters }} 米
                <template v-if="checkin.allowMeters != null">（允许 {{ checkin.allowMeters }} 米）</template>
                <template v-if="checkin.accuracyMeters != null"> · 精度 ±{{ checkin.accuracyMeters }}m</template>
              </template>
              <template v-else>尚未测距，点击「刷新状态与定位」或「测距定位」获取真实位置</template>
            </div>
          </div>
          <span
            v-if="checkin.inRange != null"
            class="status-line"
            :class="checkin.inRange ? 'ok' : 'bad'"
          >
            {{ checkin.inRange ? '在范围内' : '超出范围' }}
          </span>
        </div>
      </div>

      <p
        v-if="checkin.messageErr && checkin.message"
        class="cap-3"
        style="margin: 0 0 10px; color: var(--danger); line-height: 1.55"
      >
        {{ checkin.message }}
      </p>

      <div class="row" style="gap: 10px; flex-wrap: wrap">
        <button
          v-ripple
          type="button"
          class="btn primary press"
          style="height: 36px"
          :disabled="!checkin.canSign || !!checkin.signing || !!checkin.busy"
          @click="$emit('action', 'checkin-submit')"
        >
          {{ checkin.signing ? '正在定位签到…' : checkin.hasQd ? '今日已签到' : '一键定位签到' }}
        </button>
        <button
          v-ripple
          type="button"
          class="btn ghost press"
          style="height: 36px"
          :disabled="!!checkin.busy || !!checkin.signing"
          @click="$emit('action', 'checkin-refresh', true)"
        >
          <Icon name="refresh" :size="15" :class="{ spin: !!checkin.busy }" />
          {{ checkin.busy ? '刷新中…' : '刷新状态与定位' }}
        </button>
        <button
          v-ripple
          type="button"
          class="btn ghost press"
          style="height: 36px"
          :disabled="!!checkin.locating || !!checkin.signing"
          @click="$emit('action', 'checkin-locate')"
        >
          {{ checkin.locating ? '定位中…' : '测距定位' }}
        </button>
        <button
          v-ripple
          type="button"
          class="btn ghost press"
          style="height: 36px"
          @click="$emit('action', 'checkin-open-web')"
        >
          打开官方查寝页
        </button>
      </div>
    </Sheet>

    <Sheet
      v-if="cardSheet"
      title="校园虚拟卡"
      :subtitle="card.cardNo ? `卡号 ${card.cardNo}` : '一校通 · 统一身份认证'"
      @close="cardSheet = false"
    >
      <div class="list m3-seg-list" style="margin-bottom: 12px">
        <div class="list-row m3-seg-item">
          <div class="grow">
            <div class="lesson-name">当前余额</div>
            <div class="lesson-meta">{{ card.bound ? '登录态有效' : card.hasBalance ? '登录已失效' : '尚未绑定校园卡' }}</div>
          </div>
          <span class="num" style="font-size: var(--t-xl)">
            {{ card.hasBalance ? `¥${card.balance}` : '—' }}
          </span>
        </div>
        <div v-if="card.holder || card.name" class="list-row m3-seg-item">
          <div class="grow">
            <div class="lesson-name">持卡人</div>
            <div class="lesson-meta">{{ card.department || '—' }}</div>
          </div>
          <span class="cap-3">{{ card.holder || card.name }}</span>
        </div>
        <div v-if="card.validUntil" class="list-row m3-seg-item">
          <div class="grow">
            <div class="lesson-name">有效期至</div>
          </div>
          <span class="cap-3 tabular">{{ card.validUntil }}</span>
        </div>
      </div>

      <p v-if="card.error" class="cap-3" style="margin: 0 0 10px; color: var(--danger); line-height: 1.55">
        {{ card.error }}
      </p>

      <div class="row card-sheet-actions">
        <button
          v-if="card.bound"
          v-ripple
          type="button"
          class="btn primary press"
          :disabled="!!card.busy"
          @click="$emit('action', 'card-refresh')"
        >
          <Icon name="refresh" :size="15" :class="{ spin: !!card.busy }" />
          {{ card.busy ? '刷新中…' : '刷新余额' }}
        </button>
        <button
          v-else
          v-ripple
          type="button"
          class="btn primary press"
          :disabled="!!card.busy"
          @click="$emit('action', 'card-bind')"
        >
          {{ card.busy ? '登录中…' : '登录统一身份' }}
        </button>
        <button
          v-if="canRechargeCard"
          v-ripple
          type="button"
          class="btn primary press"
          @click="openCardRechargeSheet"
        >
          充值
        </button>
      </div>
      <div class="row card-sheet-actions">
        <button
          v-ripple
          type="button"
          class="btn ghost press"
          @click="openBathFromCard"
        >
          <Icon name="droplet" :size="15" />
          预约澡堂用水码
        </button>
        <button
          v-if="card.bound"
          v-ripple
          type="button"
          class="btn ghost press"
          @click="$emit('action', 'card-bind')"
        >
          重新登录
        </button>
      </div>
    </Sheet>

    <Sheet v-if="cardRechargeSheet" title="校园卡充值" @close="cardRechargeSheet = false">
      <div class="form">
        <div class="list m3-seg-list card-recharge-details">
          <div class="list-row m3-seg-item">
            <span class="lesson-name grow">学工号</span>
            <span class="cap-3 tabular">{{ card.cardNo }}</span>
          </div>
          <div class="list-row m3-seg-item">
            <span class="lesson-name grow">当前余额</span>
            <span class="num tabular">¥{{ card.balance }}</span>
          </div>
          <div class="list-row m3-seg-item">
            <span class="lesson-name grow">支付方式</span>
            <span class="cap-3">农行掌银支付</span>
          </div>
        </div>

        <div class="card-recharge-presets" role="group" aria-label="快捷金额">
          <button
            v-for="preset in rechargePresets"
            :key="preset"
            v-ripple
            type="button"
            class="chip raised-sm press"
            :class="{ on: rechargeAmount === preset }"
            :aria-pressed="rechargeAmount === preset"
            :disabled="card.recharging"
            @click="rechargeAmountText = String(preset)"
          >
            ¥{{ preset }}
          </button>
        </div>

        <label class="field">
          <span class="field-label">充值金额（元）</span>
          <input
            class="field-input inset tabular"
            type="text"
            inputmode="numeric"
            :value="rechargeAmountText"
            :aria-invalid="!!rechargeAmountText && !rechargeAmountValid"
            aria-describedby="card-recharge-hint"
            :disabled="card.recharging"
            @input="setRechargeAmount"
          />
          <small id="card-recharge-hint" class="card-recharge-hint">仅支持 10–500 元整数 · 开放时间 05:00–23:00</small>
        </label>
        <p v-if="rechargeAmountText && !rechargeAmountValid" class="form-error" role="alert">充值金额须为 10–500 元整数</p>
        <p v-if="card.rechargeError" class="form-error" role="alert">{{ card.rechargeError }}</p>
      </div>
      <template #foot>
        <button
          v-ripple
          type="button"
          class="btn primary block press"
          :disabled="!rechargeAmountValid || card.recharging"
          @click="submitCardRecharge"
        >
          {{ card.recharging ? '正在跳转农行支付…' : `去支付 ¥${rechargeAmountText === '' ? '—' : rechargeAmount}` }}
        </button>
      </template>
    </Sheet>

    <Sheet
      v-if="bathSheet"
      title="澡堂用水码"
      :subtitle="bath.activeOrder ? bath.activeOrder.bathroomName : activeBathRoom ? activeBathRoom.name : '一校通 · 浴室预约'"
      @close="closeBathSheet"
    >
      <!-- 最近一次有效预约码（放大突出展示） -->
      <div v-if="bath.activeOrder" class="bath-active-card inset-sm">
        <div class="row between" style="gap: 8px">
          <span class="badge ok">当前有效用水码</span>
          <span class="cap-3">{{ bath.activeOrder.orderDate }}</span>
        </div>
        <div class="bath-code-big tabular">
          {{ formatBathCode(bath.activeOrder.verificationCode) }}
        </div>
        <div class="lesson-meta" style="text-align: center; font-weight: 600">
          {{ bath.activeOrder.bathroomName }}
        </div>
        <div class="row" style="gap: 10px; justify-content: center; margin-top: 14px; flex-wrap: wrap">
          <button
            v-ripple
            type="button"
            class="btn primary press"
            style="height: 38px"
            @click="$emit('action', 'copy-text', { text: bath.activeOrder.verificationCode, label: '用水码' })"
          >
            <Icon name="copy" :size="15" />
            复制用水码
          </button>
          <button
            v-if="!bathRevokeConfirm"
            v-ripple
            type="button"
            class="btn ghost press"
            style="height: 38px; color: var(--danger)"
            :disabled="!!bath.revoking"
            @click="bathRevokeConfirm = true"
          >
            取消预约
          </button>
          <template v-else>
            <button
              v-ripple
              type="button"
              class="btn danger press"
              style="height: 38px"
              :disabled="!!bath.revoking"
              @click="
                () => {
                  bathRevokeConfirm = false
                  $emit('action', 'bath-revoke', bath.activeOrder.orderNo)
                }
              "
            >
              {{ bath.revoking ? '取消中…' : '确认取消' }}
            </button>
            <button
              v-ripple
              type="button"
              class="btn ghost press"
              style="height: 38px"
              @click="bathRevokeConfirm = false"
            >
              保留
            </button>
          </template>
        </div>
      </div>

      <!-- 提示信息 -->
      <p
        v-if="bath.message || bath.error"
        class="cap-3"
        style="margin: 10px 0 0; line-height: 1.55"
        :style="{ color: bath.messageErr || bath.error ? 'var(--danger)' : 'var(--success)' }"
      >
        {{ bath.message || bath.error }}
      </p>

      <!-- 未绑定或会话失效引导 -->
      <div v-if="!bath.bound && !bath.bathrooms?.length" class="card inset-sm" style="margin-top: 12px; padding: 14px">
        <div class="lesson-name">需要统一身份登录态</div>
        <div class="lesson-meta" style="margin-top: 4px; line-height: 1.5">
          请先登录校园卡/统一身份，或在下方点击直接打开统一身份登录页。
        </div>
        <div class="row" style="margin-top: 10px; gap: 10px">
          <button v-ripple type="button" class="btn primary press" style="height: 34px" @click="$emit('action', 'card-bind')">
            登录统一身份
          </button>
          <button
            v-ripple
            type="button"
            class="btn ghost press"
            style="height: 34px"
            :disabled="!!bath.busy"
            @click="$emit('action', 'bath-refresh')"
          >
            {{ bath.busy ? '刷新中…' : '重试加载' }}
          </button>
        </div>
      </div>

      <!-- 浴室预约逻辑：首次选默认浴室，之后直接一键预约 + 选择其他浴室 -->
      <template v-else>
        <div v-if="!bath.bathrooms?.length && bath.busy" class="empty" style="padding: 20px 0">
          <span class="spin" /> 正在读取浴室列表…
        </div>

        <!-- 首次使用：提示选择默认浴室 -->
        <div v-else-if="!bath.defaultCode" class="bath-room-bar inset-sm">
          <div class="row between" style="gap: 8px">
            <span class="lesson-name">请选择默认浴室</span>
            <button
              v-ripple
              type="button"
              class="btn ghost press"
              style="height: 30px"
              :disabled="!!bath.busy"
              @click="$emit('action', 'bath-refresh')"
            >
              <Icon name="refresh" :size="14" :class="{ spin: !!bath.busy }" />
              {{ bath.busy ? '刷新中…' : '刷新' }}
            </button>
          </div>
          <p class="cap-3" style="margin: 0; line-height: 1.55">
            首次预约请先选择常用的就近浴室，选定后下次打开即可直接一键预约。
          </p>
          <div class="bath-chips">
            <button
              v-for="room in bath.bathrooms || []"
              :key="room.code"
              v-ripple
              type="button"
              class="chip inset-sm press"
              :class="{ on: room.code === bath.selectedCode }"
              @click="pickDefaultBathRoom(room.code)"
            >
              {{ room.name }}
            </button>
          </div>
        </div>

        <!-- 已设默认浴室：默认只显示当前浴室 + 选择其他浴室按钮 + 一键预约 -->
        <template v-else>
          <div class="bath-room-bar inset-sm">
            <div class="row between" style="gap: 8px">
              <div class="grow" style="min-width: 0">
                <div class="row" style="gap: 8px; flex-wrap: wrap">
                  <span class="lesson-name ellipsis">{{ activeBathRoom?.name || '已选浴室' }}</span>
                  <span v-if="isUsingDefaultRoom" class="badge soft">默认浴室</span>
                </div>
                <div class="cap-3" style="margin-top: 3px">
                  <template v-if="bath.terminalsBusy">查询喷头余量…</template>
                  <template v-else-if="bath.freeTerminals != null">剩余喷头：{{ bath.freeTerminals }} 个</template>
                  <template v-else-if="activeBathRoom && !activeBathRoom.slots?.length">当前暂未开放</template>
                  <template v-else>点击下方按钮即可快速生成用水码</template>
                </div>
              </div>
              <div class="row" style="gap: 6px; flex: none">
                <button
                  v-ripple
                  type="button"
                  class="btn ghost press"
                  style="height: 32px; padding: 0 11px; font-size: var(--t-xs)"
                  @click="bathRoomPickerOpen = !bathRoomPickerOpen"
                >
                  {{ bathRoomPickerOpen ? '收起列表' : '选择其他浴室' }}
                </button>
                <button
                  v-ripple
                  type="button"
                  class="icon-btn inset-sm press"
                  style="width: 32px; height: 32px"
                  aria-label="刷新浴室状态"
                  :disabled="!!bath.busy"
                  @click="$emit('action', 'bath-refresh')"
                >
                  <Icon name="refresh" :size="15" :class="{ spin: !!bath.busy }" />
                </button>
              </div>
            </div>

            <div v-if="!isUsingDefaultRoom && activeBathRoom" class="row" style="gap: 8px; flex-wrap: wrap">
              <button
                v-ripple
                type="button"
                class="btn ghost press"
                style="height: 28px; padding: 0 10px; font-size: var(--t-xs)"
                @click="pickDefaultBathRoom(activeBathRoom.code)"
              >
                设为默认浴室
              </button>
              <button
                v-if="defaultBathRoom"
                v-ripple
                type="button"
                class="btn ghost press"
                style="height: 28px; padding: 0 10px; font-size: var(--t-xs)"
                @click="pickOtherBathRoom(defaultBathRoom.code)"
              >
                切回默认（{{ defaultBathRoom.name }}）
              </button>
            </div>

            <div v-if="bathRoomPickerOpen" class="bath-chips" style="padding-top: 4px">
              <button
                v-for="room in bath.bathrooms || []"
                :key="room.code"
                v-ripple
                type="button"
                class="chip inset-sm press"
                :class="{ on: room.code === activeBathRoom?.code }"
                @click="pickOtherBathRoom(room.code)"
              >
                {{ room.name }}
              </button>
            </div>
          </div>

          <div v-if="activeBathRoom" class="row" style="margin-top: 14px; gap: 10px">
            <button
              v-ripple
              type="button"
              class="btn primary press grow"
              style="height: 44px"
              :disabled="!!bath.activeOrder || !!bath.ordering || !!bath.busy || !activeBathRoom.slots?.length"
              @click="
                $emit('action', 'bath-order', {
                  code: activeBathRoom.code,
                  slot: activeBathRoom.slots?.[0] || bath.selectedSlot || '',
                })
              "
            >
              {{
                bath.ordering
                  ? '正在生成用水码…'
                  : bath.activeOrder
                    ? '当前已有有效用水码'
                    : !activeBathRoom.slots?.length
                      ? '当前暂未开放'
                      : `一键预约 · ${activeBathRoom.name}`
              }}
            </button>
          </div>
        </template>
      </template>

      <!-- 历史记录二级页面入口 -->
      <button
        v-if="bath.bound || bath.history?.length"
        v-ripple
        type="button"
        class="list-row press bath-history-entry"
        @click="bathHistorySheet = true"
      >
        <div class="icon-box inset-sm tint-slate"><Icon name="clock" :size="18" /></div>
        <div class="grow" style="min-width: 0">
          <div class="lesson-name">预约历史记录</div>
          <div class="lesson-meta ellipsis">
            {{ bath.history?.length ? `近 7 天共 ${bath.history.length} 条记录（仅最新预约码生效）` : '近 7 天暂无预约记录' }}
          </div>
        </div>
        <Icon name="chevron-right" :size="17" style="color: var(--ink-3)" />
      </button>
    </Sheet>

    <!-- 预约历史记录二级页面 -->
    <Sheet
      v-if="bathHistorySheet"
      title="预约历史记录"
      subtitle="近 7 天记录 · 仅最新一次预约码生效"
      @close="bathHistorySheet = false"
    >
      <div v-if="bath.history?.length" class="list m3-seg-list">
        <div v-for="(h, idx) in bath.history" :key="idx" class="list-row m3-seg-item">
          <div class="grow" style="min-width: 0">
            <div class="lesson-name ellipsis">{{ h.bathroomName }}</div>
            <div class="lesson-meta ellipsis">{{ h.orderDate }}</div>
          </div>
          <div style="text-align: right; flex: none">
            <div class="tabular" style="font-size: var(--t-md); font-weight: 750">
              {{ formatBathCode(h.verificationCode) || '—' }}
            </div>
            <div class="cap-3">{{ h.status }}</div>
          </div>
        </div>
      </div>
      <div v-else class="empty" style="padding: 28px 0">近 7 天暂无预约记录</div>
    </Sheet>
  </div>
</template>
