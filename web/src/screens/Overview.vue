<script setup>
import { computed, ref } from 'vue'
import Icon from '../components/Icon.vue'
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

const today = computed(() => props.data.today || {})
const week = computed(() => props.data.week || {})
const stats = computed(() => props.data.stats || {})
const card = computed(() => props.data.card || {})
const power = computed(() => props.data.power || {})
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

const DEFAULT_SECTIONS = ['timeline', 'card', 'exams', 'semester', 'week', 'grades']
const sections = computed(() => {
  const list = props.data.overview?.length
    ? props.data.overview
    : DEFAULT_SECTIONS.map((id) => ({ id, visible: true }))
  const visible = list.filter((s) => s.visible && DEFAULT_SECTIONS.includes(s.id))

  /*
   * 考试倒计时永远在时钟/校园卡那张合成卡之后。
   *
   * 旧版持久化的排布是「课程状态 → 考试 → 校园卡」，原生那边的迁移一旦没命中
   * （设备上存过自定义顺序），考试卡就还会顶在首屏。这里最后再兜一次：
   * 顺序表把它排到前面也不照做，保证「时钟卡下面才是考试」。
   */
  const deckAt = visible.findIndex((s) => s.id === 'card' || s.id === 'grades')
  const examAt = visible.findIndex((s) => s.id === 'exams')
  if (deckAt >= 0 && examAt >= 0 && examAt < deckAt) {
    const [exam] = visible.splice(examAt, 1)
    visible.splice(deckAt, 0, exam)
  }
  return visible
})

/**
 * 校园卡与寝室电费合成一张「叠层卡」。
 *
 * 两张小卡各自占一块 22px 圆角，摞起来才像同一块料上削出来的；分开摆就是列表。
 * 顺序仍听设置：先出现的当锚点，另一个不再单独渲染。
 */
const DECK = ['card', 'grades']
const deckAnchor = computed(() => {
  const ids = sections.value.map((s) => s.id)
  return DECK.find((id) => ids.includes(id)) || ''
})
const deck = computed(() => {
  const ids = sections.value.map((s) => s.id)
  return {
    card: ids.includes('card'),
    grades: ids.includes('grades'),
  }
})

function onCardTap() {
  if (card.value.bound) emit('action', 'card-refresh')
  else emit('action', 'card-bind')
}

/* ---------------- 表盘 ---------------- */

/* 秒针不再自己开一个 setInterval：和状态判断共用上面那支心跳，
   否则"钟走到的位置"和"状态算到的时间"会在整分钟那一刻错开一帧。 */

const hands = computed(() => {
  const d = clockTime.value
  const m = d.getMinutes()
  return { h: (d.getHours() % 12) * 30 + m * 0.5, m: m * 6 }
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

    <template v-for="s in sections" :key="s.id">
      <!-- 课程状态：整页只有这一张用 large 影，它是首屏的主角 -->
      <section
        v-if="s.id === 'timeline'"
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
      <section v-else-if="s.id === 'exams' && upcomingExams.length" class="card raised exams-overview-card">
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
        时钟 + 校园卡 + 寝室电费：一块卡切三区。
        左：表盘 —— 圆环上那段弧是当前这节课的剩余时长，会随时间缩短；
        右上：校园卡一行（余额 / 卡号 / 有效期）；
        右下：寝室电费一行（剩余电量 / 剩余金额 / 房间）。
      -->
      <section v-else-if="s.id === deckAnchor" class="hero">
        <div class="hero-clock">
          <svg class="hero-dial" viewBox="0 0 200 200" aria-hidden="true">
            <circle class="dial-track" cx="100" cy="100" r="86" />
            <path
              v-for="seg in dialSegs"
              :key="seg.key"
              class="dial-seg"
              :class="{ now: seg.now, exam: seg.exam }"
              :d="seg.d"
              :style="{ stroke: seg.stroke, color: seg.stroke }"
            />
            <!--
              数字画三遍：外圈宽模糊当光晕、中间紧模糊当亮边、最后是本体。
              只在有课在上时亮（.on），空闲时退成普通刻度。
            -->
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

        <div class="hero-side">
          <div
            v-if="deck.card"
            v-ripple
            class="hero-card hero-card--card press"
            role="button"
            tabindex="0"
            @click="onCardTap"
          >
            <span class="hero-tag">校园卡</span>
            <b v-fit class="hero-bal tabular" data-fit-min="0.55">
              {{ card.hasBalance ? `¥${card.balance}` : '未登录' }}
            </b>
            <div class="hero-meta">
              <span class="ellipsis">{{ card.cardNo || '点击登录' }}</span>
              <span v-if="card.validUntil" class="hero-dim">至 {{ card.validUntil.slice(0, 4) }}</span>
              <span v-if="card.error" class="hero-warn" :title="card.error">需重新登录</span>
            </div>
          </div>

          <div v-if="deck.grades" class="hero-card hero-card--power">
            <span class="hero-tag">寝室电费</span>
            <b v-fit class="hero-bal tabular" data-fit-min="0.55">{{ power.kwh || '—'
              }}<span v-if="power.kwh" class="hero-unit"> 度</span></b>
            <div class="hero-meta">
              <span class="ellipsis">{{ power.room || '未读取' }}</span>
              <span v-if="power.money" class="hero-dim">¥{{ power.money }}</span>
              <span v-if="power.error" class="hero-warn" :title="power.error">需重新登录</span>
            </div>
          </div>
        </div>
      </section>

      <!-- 学期进度：本周的课量画成一根竖条，右上角是学期代号 -->
      <section v-else-if="s.id === 'semester'" class="card raised semester-card">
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
      <section v-else-if="s.id === 'week'" class="card raised">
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
  </div>
</template>
