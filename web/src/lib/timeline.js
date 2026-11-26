/**
 * 课表纵向时间轴 —— 原生 OverviewLogic.kt 的移植。
 *
 * 横屏整周视图不是「12 个等高的节次格子」，而是**按分钟定位**：
 *   ① 先算出这一天实际的时间范围（课程最早开始 … 最晚结束，留余量）；
 *   ② 把时间轴切成「有课段 / 空档段」，超过 40 分钟的空档（午休）压成一小截；
 *   ③ 每节课按它在有效分钟坐标里的位置摆，高度由**内容**决定，时间槽只是上限。
 *
 * 为什么不能等分节次：节次高度是硬切的，短课装不下课名 + 地点，长课又空一大片；
 * 而且中午那两小时会占掉半屏。原生的 autoScale 就是为了「再短的课也装得下文字」。
 */

/** 超过这么久没课，就把这段空档压扁。 */
const COLLAPSE_MIN_GAP = 40

/** 被压扁的空档占多少分钟的高度当量（不是真实时间，只用于换算）。 */
const COLLAPSED_GAP_HEIGHT_MINUTES = 22

const DEFAULT_DAY_START = 8 * 60
const DEFAULT_DAY_END = 18 * 60 + 10
const TOP_PADDING_MINUTES = 15
const BOTTOM_PADDING_MINUTES = 25

/** 一行文字的高度估计，与 .wg-block 的 line-height 对齐。 */
const LINE_HEIGHT = 17
/** 课程卡上下内边距合计。 */
const CARD_PADDING = 8

function minOf(list) {
  return list.reduce((a, b) => (a < b ? a : b), Infinity)
}
function maxOf(list) {
  return list.reduce((a, b) => (a > b ? a : b), -Infinity)
}

/** 一天的纵向范围（分钟）。有课时以真实课程向外留余量，没课时退回默认作息。 */
export function dayBoundsOf(lessons) {
  if (!lessons.length) return { start: DEFAULT_DAY_START, end: DEFAULT_DAY_END }
  const earliest = minOf(lessons.map((l) => l.startMinute))
  const latest = maxOf(lessons.map((l) => l.endMinute))
  let start = Math.min(DEFAULT_DAY_START, earliest) - TOP_PADDING_MINUTES
  if (start < 0) start = 0
  const end = Math.max(DEFAULT_DAY_END, latest) + BOTTOM_PADDING_MINUTES
  return { start, end }
}

/**
 * 把时间轴切成「有课段 / 空档段」，并标出哪些空档要被压扁。
 *
 * 午休 11:30–14:30 如果按真实比例铺开，整张课表就是两大片空白。
 */
export function timeSlotsOf(bounds, lessons) {
  if (bounds.end <= bounds.start) return []

  // 有课区间：裁到范围内 + 合并重叠
  const raw = lessons
    .map((l) => [
      Math.max(bounds.start, Math.min(bounds.end, l.startMinute)),
      Math.max(bounds.start, Math.min(bounds.end, l.endMinute)),
    ])
    .filter(([a, b]) => b > a)
    .sort((x, y) => x[0] - y[0])

  const busy = []
  for (let i = 0; i < raw.length; i += 1) {
    const [from, to] = raw[i]
    const last = busy[busy.length - 1]
    if (last && from <= last[1]) last[1] = Math.max(last[1], to)
    else busy.push([from, to])
  }

  const out = []
  let cursor = bounds.start
  busy.forEach(([from, to]) => {
    if (from > cursor) out.push(gapSlot(cursor, from))
    out.push({ from, to, collapsed: false })
    cursor = to
  })
  if (cursor < bounds.end) out.push(gapSlot(cursor, bounds.end))
  return out
}

function gapSlot(from, to) {
  return { from, to, collapsed: to - from >= COLLAPSE_MIN_GAP }
}

/** 分钟 → 纵向位置（0..1）。压扁的空档按固定当量算，其余按真实时长。 */
export class TimelineLayout {
  constructor(slots) {
    this.slots = slots
    this.starts = []
    let acc = 0
    slots.forEach((slot) => {
      this.starts.push(acc)
      acc += spanOf(slot)
    })
    this.effectiveMinutes = Math.max(1, acc)
  }

  fractionOf(minute) {
    const { slots } = this
    if (!slots.length) return 0
    let idx = slots.findIndex((s) => minute >= s.from && minute <= s.to)
    if (idx < 0) idx = slots.length - 1
    const slot = slots[idx]
    const span = spanOf(slot)
    const ratio = slot.to <= slot.from ? 0 : Math.min(1, Math.max(0, (minute - slot.from) / (slot.to - slot.from)))
    const pos = this.starts[idx] + span * ratio
    return Math.min(1, Math.max(0, pos / this.effectiveMinutes))
  }

  rangeOf(fromMinute, toMinute) {
    return [this.fractionOf(fromMinute), this.fractionOf(toMinute)]
  }
}

function spanOf(slot) {
  return slot.collapsed ? COLLAPSED_GAP_HEIGHT_MINUTES : slot.to - slot.from
}

const CAMPUS_SUFFIXES = ['校区', '学院', '教学区', '本部']

/**
 * 教室拆成「校区 / 教室」两行。
 *
 * 行数恒定（有校区就两行），所有卡片因此一样高，不会有的三行有的两行、看着参差。
 * 拆不出来就整串当教室，绝不丢信息。
 */
export function placePartsOf(place) {
  const text = String(place || '').trim()
  if (!text) return []
  const space = text.indexOf(' ')
  if (space > 0 && space < text.length - 1) {
    const campus = text.slice(0, space).trim()
    const room = text.slice(space + 1).trim()
    if (campus && room) return [campus, room]
  }
  for (const suffix of CAMPUS_SUFFIXES) {
    const idx = text.indexOf(suffix)
    if (idx >= 0) {
      const cut = idx + suffix.length
      if (cut < text.length) {
        const campus = text.slice(0, cut).trim()
        const room = text.slice(cut).trim()
        if (campus && room) return [campus, room]
      }
    }
  }
  if (CAMPUS_SUFFIXES.some((s) => text.endsWith(s))) return [text]
  return [text]
}

/** 一节课的卡片最少要多高：横屏紧凑 1 行课名 + 地点；竖屏整周给足 3–4 行自然折行高度。 */
export function cardHeightFor(lesson, compact = false) {
  if (compact) return 96
  return (1 + placePartsOf(lesson.place).length) * LINE_HEIGHT + CARD_PADDING
}

/**
 * 每分钟占多少像素。
 *
 * 每节课的高度 = 时长 × scale，这个高度必须装得下它的文字；
 * 于是取「需要高度 / 时长」的最大值 —— 最短的课也不会把文字挤掉，长课自然更宽松。
 */
export function autoScale(lessons, min = 1, max = 1.5, compact = false) {
  let scale = min
  lessons.forEach((l) => {
    const duration = l.endMinute - l.startMinute
    if (duration <= 0) return
    const need = cardHeightFor(l, compact) / duration
    if (need > scale) scale = need
  })
  return Math.min(max, scale)
}
