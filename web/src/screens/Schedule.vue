<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import Icon from '../components/Icon.vue'
import Sheet from '../components/Sheet.vue'
import * as B from '../lib/bridge'
import { useClock } from '../lib/clock'
import { useHeadCollapse } from '../lib/head'
import { courseTone, minutes, splitDate } from '../lib/format'
import { autoScale, dayBoundsOf, placePartsOf, timeSlotsOf, TimelineLayout } from '../lib/timeline'

/**
 * 课表。
 *
 * 升级要点：
 * 1. 竖屏默认展示整周课表（7 列，或开启「无课周末自动收起」时折叠为 5 列），
 *    同时顶栏提供 M3E Connected Toggle 一键切换「周 / 日」。
 * 2. 顶部日期条（WeekStripPager）支持横向滑动翻越整学期所有周，
 *    周视图下下方课表网格（WeekGridPager）同步横向滑动；
 *    滑动跨周时右上角「第 X 周」实时自动刷新，静止后静默同步回原生持久化。
 * 3. 点击任意课程块弹出 M3 课程详情 BottomSheet，支持跳转记一场该课程的考试。
 */
const props = defineProps({
  data: { type: Object, required: true },
  dark: Boolean,
})
const emit = defineEmits(['action'])

const week = computed(() => props.data.week || {})
const ui = computed(() => props.data.ui || {})
const isM3e = computed(() => ui.value.style !== 'Neo')
const scheduleViewMode = computed(() => (ui.value.scheduleViewMode === 'day' ? 'day' : 'week'))
const scheduleDays = computed(() => (Number(ui.value.scheduleDays) === 7 ? 7 : 5))

/* ---------------- 横竖屏与视图模式 ---------------- */

const wide = ref(false)
function syncWide() {
  wide.value = window.innerWidth > window.innerHeight
  nextTick(() => snapContainersTo(activeWeekIdx.value, false))
}

const showWeekGrid = computed(() => wide.value || scheduleViewMode.value !== 'day')

/* ---------------- 整学期周数组 ---------------- */

const weeks = computed(() => {
  const list = props.data.allWeeks
  if (Array.isArray(list) && list.length) return list
  return [
    {
      no: Math.max(1, Number(week.value.no) || 1),
      start: week.value.start || '',
      end: week.value.end || '',
      days: props.data.weekDays || [],
    },
  ]
})

const totalWeeks = computed(() => Math.max(weeks.value.length, Number(week.value.total) || weeks.value.length))

const curWeek = computed(() => {
  const t = Number(week.value.todayNo) || 0
  return t > 0 ? t : Math.max(1, Number(week.value.no) || 1)
})

const curWeekIdx = computed(() => {
  const idx = weeks.value.findIndex((w) => Number(w.no) === curWeek.value)
  return idx >= 0 ? idx : 0
})

const snapshotWeekIdx = computed(() => {
  const raw = props.data.weekIndex
  if (typeof raw === 'number' && !Number.isNaN(raw)) {
    return Math.max(0, Math.min(weeks.value.length - 1, raw))
  }
  const byNo = weeks.value.findIndex((w) => Number(w.no) === Number(week.value.no))
  return byNo >= 0 ? byNo : curWeekIdx.value
})

const activeWeekIdx = ref(snapshotWeekIdx.value)
const activeWeek = computed(() => weeks.value[activeWeekIdx.value] || weeks.value[0] || { no: 1, days: [] })
const weekNo = computed(() => Math.max(1, Number(activeWeek.value?.no) || 1))
const activeDays = computed(() => activeWeek.value?.days || [])

function visibleDaysOf(w) {
  const days = w?.days || []
  if (scheduleDays.value === 5 && days.length >= 5) {
    return days.slice(0, 5)
  }
  return days
}

const activeVisibleDays = computed(() => visibleDaysOf(activeWeek.value))

/* ---------------- 单日时间轴选中日 ---------------- */

const pick = ref(Math.max(0, activeVisibleDays.value.findIndex((d) => d.isToday)))

watch([activeWeekIdx, scheduleDays], () => {
  const days = activeVisibleDays.value
  const todayIdx = days.findIndex((d) => d.isToday)
  if (todayIdx >= 0) {
    pick.value = todayIdx
  } else if (pick.value >= days.length) {
    pick.value = Math.max(0, days.length - 1)
  }
})

const day = computed(() => activeVisibleDays.value[pick.value] || activeVisibleDays.value[0] || null)
const date = computed(() => splitDate(day.value?.date))
const isToday = computed(() => !!day.value?.isToday)

function onPickDay(i) {
  pick.value = i
}

function total(list) {
  return list.reduce((s, l) => s + Math.max(1, Math.round((minutes(l.endTime) - minutes(l.startTime)) / 45)), 0)
}

/* ---------------- 时间轴指标 ---------------- */

function monthTagOf(w) {
  const iso = w?.start || w?.days?.[0]?.date || ''
  const m = splitDate(iso).month
  return m ? `${m}月` : ''
}

function shortPlace(place) {
  const parts = placePartsOf(place)
  if (!parts.length) return ''
  return `@${parts[parts.length - 1]}`
}

const { now } = useClock()
const hdr = useHeadCollapse()

const timeColPx = computed(() => (wide.value ? 58 : 32))

const weekMetricsList = computed(() => {
  const compact = !wide.value
  return weeks.value.map((w) => {
    const vDays = visibleDaysOf(w).map((d) => ({
      ...d,
      lessons: (d.lessons || []).map((l) => ({
        ...l,
        startMinute: minutes(l.startTime),
        endMinute: minutes(l.endTime),
      })),
    }))
    const all = vDays.flatMap((d) => d.lessons)
    const bounds = dayBoundsOf(all)
    const slots = timeSlotsOf(bounds, all)
    const layout = new TimelineLayout(slots)
    const scale = compact ? autoScale(all, 1.1, 1.65, true) : autoScale(all, 1, 1.5, false)
    const canvasH = Math.max(240, Math.round(scale * layout.effectiveMinutes))

    const noonAt = 14 * 60
    const afternoonTop =
      noonAt > bounds.start && noonAt < bounds.end
        ? Math.round(layout.fractionOf(noonAt) * canvasH)
        : null

    const nowInBounds = now.value >= bounds.start && now.value <= bounds.end
    const nowLineTop = nowInBounds ? Math.round(layout.fractionOf(now.value) * canvasH) : null

    const byMinute = new Map()
    all.forEach((l) => {
      const hit = byMinute.get(l.startMinute)
      if (!hit || l.endMinute < hit.endMinute) byMinute.set(l.startMinute, l)
    })
    const markList = [...byMinute.values()].sort((a, b) => a.startMinute - b.startMinute)
    const timeMarks = []
    let lastBottom = -Infinity
    const markH = compact ? 24 : 26
    markList.forEach((l) => {
      const top = Math.max(layout.fractionOf(l.startMinute) * canvasH, lastBottom + 6)
      if (top + markH > canvasH) return
      timeMarks.push({
        key: `${l.startMinute}`,
        top,
        start: l.startTime,
        end: l.endTime,
        section: l.startSection ? String(l.startSection) : '',
      })
      lastBottom = top + markH
    })

    return {
      no: w.no,
      days: vDays,
      allLessons: all,
      bounds,
      layout,
      canvasH,
      afternoonTop,
      nowLineTop,
      timeMarks,
    }
  })
})

const activeMetrics = computed(() => weekMetricsList.value[activeWeekIdx.value] || weekMetricsList.value[0])

function blocksOf(metrics, d) {
  const h = metrics.canvasH
  const { start, end } = metrics.bounds
  return d.lessons.map((l, i) => {
    const from = Math.max(start, Math.min(end, l.startMinute))
    const to = Math.max(start, Math.min(end, l.endMinute))
    const [a, b] = metrics.layout.rangeOf(from, to)
    return {
      key: `${d.date}-${i}-${l.startTime}`,
      lesson: l,
      day: d,
      top: Math.round(a * h),
      height: Math.max(22, Math.round((b - a) * h)),
      lines: placePartsOf(l.place),
      shortRoom: shortPlace(l.place),
      tone: courseTone(l.course),
      ongoing: now.value >= l.startMinute && now.value < l.endMinute && !!d.isToday,
    }
  })
}

/* ---------------- 左右滑动日期条 & 课表分页同步 ---------------- */

const stripRef = ref(null)
const gridPagerRef = ref(null)

let ignoreStripUntil = 0
let ignoreGridUntil = 0
let stripRaf = 0
let gridRaf = 0
let commitTimer = 0
let userScrolling = false

function clampWeekIdx(i) {
  return Math.max(0, Math.min(weeks.value.length - 1, i))
}

function snapContainersTo(idx, smooth = false) {
  const target = clampWeekIdx(idx)
  const behavior = smooth ? 'smooth' : 'auto'
  const blockMs = smooth ? 420 : 100
  const nowTs = performance.now()
  ignoreStripUntil = nowTs + blockMs
  ignoreGridUntil = nowTs + blockMs

  const strip = stripRef.value
  if (strip && strip.clientWidth > 0) {
    strip.scrollTo({ left: target * strip.clientWidth, behavior })
  }
  const grid = gridPagerRef.value
  if (grid && grid.clientWidth > 0) {
    grid.scrollTo({ left: target * grid.clientWidth, behavior })
  }
}

function scheduleCommit() {
  userScrolling = true
  clearTimeout(commitTimer)
  commitTimer = window.setTimeout(() => {
    userScrolling = false
    const idx = activeWeekIdx.value
    if (idx !== snapshotWeekIdx.value) {
      emit('action', 'week-index', idx)
    }
  }, 150)
}

function updateActiveFromEl(el) {
  const w = el.clientWidth
  if (!w) return
  const next = clampWeekIdx(Math.round(el.scrollLeft / w))
  if (next !== activeWeekIdx.value) {
    activeWeekIdx.value = next
    B.haptic('toggle')
  }
}

function onStripScroll() {
  if (performance.now() < ignoreStripUntil) return
  const strip = stripRef.value
  if (!strip) return
  scheduleCommit()
  if (stripRaf) return
  stripRaf = requestAnimationFrame(() => {
    stripRaf = 0
    updateActiveFromEl(strip)
    const grid = gridPagerRef.value
    if (grid && strip.clientWidth > 0 && grid.clientWidth > 0) {
      ignoreGridUntil = performance.now() + 90
      const ratio = strip.scrollLeft / strip.clientWidth
      grid.scrollLeft = ratio * grid.clientWidth
    }
  })
}

function onGridScroll() {
  if (performance.now() < ignoreGridUntil) return
  const grid = gridPagerRef.value
  if (!grid) return
  scheduleCommit()
  if (gridRaf) return
  gridRaf = requestAnimationFrame(() => {
    gridRaf = 0
    updateActiveFromEl(grid)
    const strip = stripRef.value
    if (strip && grid.clientWidth > 0 && strip.clientWidth > 0) {
      ignoreStripUntil = performance.now() + 90
      const ratio = grid.scrollLeft / grid.clientWidth
      strip.scrollLeft = ratio * strip.clientWidth
    }
  })
}

function scrollToWeekIdx(idx, smooth = true) {
  const target = clampWeekIdx(idx)
  const changed = target !== activeWeekIdx.value
  activeWeekIdx.value = target
  if (changed) B.haptic('toggle')
  nextTick(() => snapContainersTo(target, smooth))
  if (target !== snapshotWeekIdx.value) {
    emit('action', 'week-index', target)
  }
}

/* ---------------- 周次选择 & 回到本周 ---------------- */

const weekOpen = ref(false)

function jumpTo(n) {
  weekOpen.value = false
  const idx = weeks.value.findIndex((w) => Number(w.no) === n)
  scrollToWeekIdx(idx >= 0 ? idx : n - 1, true)
}

function goCurrentWeek() {
  scrollToWeekIdx(curWeekIdx.value, true)
}

/* ---------------- 外部周次变更同步 ---------------- */

watch(snapshotWeekIdx, (val) => {
  if (userScrolling) return
  if (val !== activeWeekIdx.value) {
    activeWeekIdx.value = val
    nextTick(() => snapContainersTo(val, false))
  }
})

watch([showWeekGrid, scheduleDays, () => weeks.value.length], () => {
  nextTick(() => snapContainersTo(activeWeekIdx.value, false))
})

onMounted(() => {
  syncWide()
  window.addEventListener('resize', syncWide)
  window.addEventListener('orientationchange', syncWide)
  nextTick(() => snapContainersTo(activeWeekIdx.value, false))
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', syncWide)
  window.removeEventListener('orientationchange', syncWide)
  cancelAnimationFrame(stripRaf)
  cancelAnimationFrame(gridRaf)
  clearTimeout(commitTimer)
})

/* ---------------- 课程详情 BottomSheet ---------------- */

const detail = ref(null)

function openDetail(lesson, d) {
  detail.value = {
    lesson,
    day: d,
    tone: courseTone(lesson.course),
  }
  B.haptic('tap')
}

const detailStatus = computed(() => {
  if (!detail.value) return ''
  const { lesson, day: d } = detail.value
  const s = minutes(lesson.startTime)
  const e = minutes(lesson.endTime)
  if (d?.isToday) {
    if (now.value >= s && now.value < e) {
      const left = Math.max(1, e - now.value)
      return `正在上课 · 还剩 ${left} 分钟`
    }
    if (now.value < s) {
      const wait = s - now.value
      const h = Math.floor(wait / 60)
      const m = wait % 60
      return h > 0 ? (m ? `${h} 小时 ${m} 分后开始` : `${h} 小时后开始`) : `${wait} 分钟后开始`
    }
    return '今日已结束'
  }
  const md = splitDate(d?.date).md
  return `${md} · ${d?.label || ''}`
})

function addExamForCourse() {
  const course = detail.value?.lesson?.course
  detail.value = null
  if (course) emit('action', 'open-exam-course', course)
}
</script>

<template>
  <div class="wrap stack sched-wrap" :class="{ 'is-wide': wide, 'is-week-grid': showWeekGrid }">
    <header class="topbar page-head sched-topbar" :style="{ '--hdr': hdr }">
      <div v-if="week.termLabel" class="sched-meta-row">
        <div class="cap page-sub ellipsis">{{ week.termLabel }}</div>
      </div>

      <div class="sched-ctrl-row">
        <div class="sched-ctrl-left">
          <!-- 竖屏提供周/日快捷切换；横屏固定整周 -->
          <div v-if="!wide" class="sched-mode-seg inset-sm" role="group" aria-label="课表视图">
            <button
              v-ripple
              type="button"
              :class="{ on: showWeekGrid }"
              @click="$emit('action', 'schedule-view', 'week')"
            >
              周
            </button>
            <button
              v-ripple
              type="button"
              :class="{ on: !showWeekGrid }"
              @click="$emit('action', 'schedule-view', 'day')"
            >
              日
            </button>
          </div>

          <!-- 5天/7天切换（默认5天） -->
          <div class="sched-mode-seg sched-days-seg inset-sm" role="group" aria-label="每周显示天数">
            <button
              v-ripple
              type="button"
              :class="{ on: scheduleDays === 5 }"
              @click="$emit('action', 'schedule-days', 5)"
            >
              5天
            </button>
            <button
              v-ripple
              type="button"
              :class="{ on: scheduleDays === 7 }"
              @click="$emit('action', 'schedule-days', 7)"
            >
              7天
            </button>
          </div>
        </div>

        <div class="row sched-right" style="gap: 6px; flex: 0 0 auto">
          <button
            v-if="weekNo !== curWeek"
            v-ripple
            type="button"
            class="chip raised-sm press back-today-pill"
            @click="goCurrentWeek"
          >
            回本周
          </button>

          <!-- 周次：点开选择整学期任意周 -->
          <div class="week-pick">
            <button
              v-ripple
              type="button"
              class="chip raised-sm press week-no-pill"
              :class="{ on: weekOpen }"
              aria-label="选择周次"
              @click="weekOpen = !weekOpen"
            >
              <span>第</span>
              <Transition name="wk-num" mode="out-in">
                <span :key="weekNo" class="wk-num-val tabular">{{ weekNo }}</span>
              </Transition>
              <span>周</span>
              <Icon
                name="chevron-down"
                :size="14"
                :style="{
                  transform: weekOpen ? 'rotate(180deg)' : 'none',
                  transition: 'transform .18s ease',
                }"
              />
            </button>

            <template v-if="!isM3e">
              <div v-if="weekOpen" class="week-pop-backdrop" @click="weekOpen = false" />
              <div v-if="weekOpen" class="week-pop raised">
                <div class="week-pop-head">
                  <span>跳到第几周</span>
                  <span class="cap-3">本周 {{ curWeek }} · 共 {{ totalWeeks }} 周</span>
                </div>
                <div class="week-pop-grid">
                  <button
                    v-for="n in totalWeeks"
                    :key="n"
                    type="button"
                    class="press"
                    :class="{ past: n < curWeek, now: n === curWeek, pick: n === weekNo && n !== curWeek }"
                    @click="jumpTo(n)"
                  >
                    {{ n }}
                  </button>
                </div>
              </div>
            </template>
          </div>
        </div>
      </div>
    </header>

    <!-- 统一的可左右滑动日期横轴：周视图与日视图共用，对齐几何与独立悬浮卡片样式完全一致 -->
    <div
      ref="stripRef"
      class="week-strip-pager day-strip-pager inset"
      :style="{ '--time-col': `${timeColPx}px` }"
      @scroll="onStripScroll"
    >
      <div
        v-for="(w, wIdx) in weeks"
        :key="`strip-${w.no}`"
        class="week-strip-page day-strip-page"
      >
        <div class="wg-corner">
          <span>{{ monthTagOf(w) }}</span>
        </div>
        <button
          v-for="(d, i) in visibleDaysOf(w)"
          :key="`h-${w.no}-${d.date}`"
          v-ripple
          type="button"
          class="day-cell"
          :class="{ on: !showWeekGrid && wIdx === activeWeekIdx && i === pick, today: d.isToday }"
          @click="onPickDay(i)"
        >
          <span class="wd">{{ d.label.replace('周', '') }}</span>
          <span class="dd tabular">{{ splitDate(d.date).day }}</span>
          <i v-if="d.lessons && d.lessons.length" class="dot" />
        </button>
      </div>
    </div>

    <!-- 整周网格视图（横屏 + 竖屏默认） -->
    <section v-if="showWeekGrid" class="week-card raised" :class="{ 'is-compact': !wide }">
      <div class="week-scroll">
        <div
          ref="gridPagerRef"
          class="week-grid-pager"
          :style="{ height: `${activeMetrics.canvasH}px` }"
          @scroll="onGridScroll"
        >
          <div
            v-for="(m, wIdx) in weekMetricsList"
            :key="`grid-${m.no}`"
            class="week-grid-page"
          >
            <div
              v-if="Math.abs(wIdx - activeWeekIdx) <= 2"
              class="week-canvas"
              :style="{ height: `${m.canvasH}px`, '--time-col': `${timeColPx}px` }"
            >
              <div class="wg-times">
                <div
                  v-for="t in m.timeMarks"
                  :key="t.key"
                  class="wg-mark"
                  :style="{ top: `${t.top}px` }"
                >
                  <template v-if="!wide">
                    <b>{{ t.section || t.start }}</b>
                    <span>{{ t.start }}</span>
                  </template>
                  <template v-else>
                    <span>{{ t.start }}</span>
                    <span>{{ t.end }}</span>
                  </template>
                </div>
              </div>

              <div
                v-for="d in m.days"
                :key="`c-${m.no}-${d.date}`"
                class="wg-col"
                :class="{ today: d.isToday }"
              >
                <div
                  v-if="m.afternoonTop !== null"
                  class="wg-noon"
                  :style="{ top: `${m.afternoonTop}px` }"
                />

                <div
                  v-if="d.isToday && m.nowLineTop !== null"
                  class="wg-now-line"
                  :style="{ top: `${m.nowLineTop}px` }"
                />

                <button
                  v-for="b in blocksOf(m, d)"
                  :key="b.key"
                  v-ripple
                  type="button"
                  class="wg-block"
                  :class="{ now: b.ongoing, compact: !wide }"
                  :style="{
                    top: `${b.top}px`,
                    height: !wide ? `${b.height}px` : undefined,
                    maxHeight: `${b.height}px`,
                    '--tone': `var(--c${b.tone})`,
                    '--tone-bg': `var(--md-c${b.tone}-bg, transparent)`,
                    '--tone-fg': `var(--md-c${b.tone}-fg, var(--c${b.tone}))`,
                  }"
                  @click="openDetail(b.lesson, d)"
                >
                  <i v-if="b.ongoing" class="wg-live-dot" aria-hidden="true" />
                  <b>{{ b.lesson.course }}</b>
                  <template v-if="!wide">
                    <span v-if="b.shortRoom" class="wg-room">{{ b.shortRoom }}</span>
                  </template>
                  <template v-else>
                    <span v-for="(line, li) in b.lines" :key="li">{{ line }}</span>
                  </template>
                </button>
              </div>
            </div>

            <div v-if="Math.abs(wIdx - activeWeekIdx) <= 1 && !m.allLessons.length" class="wg-empty-overlay">
              <div class="empty">
                <Icon name="calendar" :size="26" style="color: var(--ink-3)" />
                <div style="margin-top: 8px">第 {{ m.no }} 周没有排课</div>
              </div>
            </div>
          </div>
        </div>
      </div>
    </section>

    <!-- 竖屏单日时间轴模式 -->
    <section v-else class="card raised">
        <div class="card-head">
          <div>
            <h2 class="h3">{{ date.month }}月{{ date.day }}日 · {{ day?.label }}</h2>
            <div class="cap-3" style="margin-top: 4px">
              {{ day?.lessons?.length || 0 }} 节 · 约 {{ total(day?.lessons || []) }} 课时
            </div>
          </div>
          <span v-if="isToday" class="badge soft">今天</span>
        </div>

        <div v-if="day?.lessons?.length" class="list m3-seg-list">
          <button
            v-for="(l, i) in day.lessons"
            :key="i"
            v-ripple
            type="button"
            class="lesson m3-seg-item press"
            style="width: 100%; text-align: left"
            @click="openDetail(l, day)"
          >
            <div class="lesson-time">
              {{ l.startTime }}
              <span class="end">{{ l.endTime }}</span>
            </div>
            <div class="lesson-body">
              <div class="lesson-mark" :style="{ background: `var(--c${courseTone(l.course)})` }" />
              <div class="grow">
                <div class="lesson-name ellipsis">{{ l.course }}</div>
                <div class="lesson-meta ellipsis">
                  {{ l.place }}<template v-if="l.teacher"> · {{ l.teacher }}</template> · {{ l.sectionLabel }}
                </div>
              </div>
            </div>
          </button>
        </div>
        <div v-else class="empty">
          <Icon name="calendar" :size="26" style="color: var(--ink-3)" />
          <div style="margin-top: 8px">这天没有课</div>
        </div>
    </section>

    <!-- M3E 周次选择 BottomSheet -->
    <Sheet
      v-if="weekOpen && isM3e"
      title="选择周次"
      :subtitle="`本周第 ${curWeek} 周 · 共 ${totalWeeks} 周`"
      @close="weekOpen = false"
    >
      <div class="m3-week-grid">
        <button
          v-for="n in totalWeeks"
          :key="n"
          v-ripple
          type="button"
          class="m3-week-cell press"
          :class="{
            past: n < curWeek,
            now: n === curWeek,
            pick: n === weekNo,
          }"
          @click="jumpTo(n)"
        >
          <span class="tabular">{{ n }}</span>
          <span v-if="n === curWeek" class="wk-tag">本周</span>
        </button>
      </div>
      <template #foot>
        <button
          v-if="weekNo !== curWeek"
          v-ripple
          type="button"
          class="btn ghost"
          @click="jumpTo(curWeek)"
        >
          回到本周（第 {{ curWeek }} 周）
        </button>
        <span class="grow" />
        <button v-ripple type="button" class="btn primary" @click="weekOpen = false">完成</button>
      </template>
    </Sheet>

    <!-- 课程详情 BottomSheet -->
    <Sheet
      v-if="detail"
      :title="detail.lesson.course"
      :subtitle="detailStatus"
      @close="detail = null"
    >
      <div class="course-detail-head">
        <span
          class="course-detail-pill"
          :style="{
            background: `var(--md-c${detail.tone}-bg, var(--primary-soft))`,
            color: `var(--md-c${detail.tone}-fg, var(--c${detail.tone}))`,
          }"
        >
          {{ detail.lesson.sectionLabel || '课程' }}
        </span>
        <span class="cap-3 tabular">{{ detail.lesson.startTime }} – {{ detail.lesson.endTime }}</span>
      </div>

      <div class="list m3-seg-list" style="margin-top: 12px">
        <div class="list-row m3-seg-item">
          <div class="icon-box inset-sm tint-blue"><Icon name="pin" :size="18" /></div>
          <div class="grow">
            <div class="lesson-meta">上课地点</div>
            <div class="lesson-name">{{ detail.lesson.place || '地点待定' }}</div>
          </div>
        </div>
        <div class="list-row m3-seg-item">
          <div class="icon-box inset-sm tint-teal"><Icon name="user" :size="18" /></div>
          <div class="grow">
            <div class="lesson-meta">任课教师</div>
            <div class="lesson-name">{{ detail.lesson.teacher || '未填写' }}</div>
          </div>
        </div>
        <div class="list-row m3-seg-item">
          <div class="icon-box inset-sm tint-amber"><Icon name="clock" :size="18" /></div>
          <div class="grow">
            <div class="lesson-meta">节次与时间</div>
            <div class="lesson-name">
              {{ detail.lesson.sectionLabel || '—' }} · {{ detail.lesson.startTime }} – {{ detail.lesson.endTime }}
            </div>
          </div>
        </div>
        <div class="list-row m3-seg-item">
          <div class="icon-box inset-sm tint-violet"><Icon name="calendar" :size="18" /></div>
          <div class="grow">
            <div class="lesson-meta">上课日期</div>
            <div class="lesson-name">{{ detail.day?.date || '—' }} · {{ detail.day?.label || '' }}</div>
          </div>
        </div>
      </div>

      <template #foot>
        <button v-ripple type="button" class="btn ghost" @click="detail = null">关闭</button>
        <span class="grow" />
        <button v-ripple type="button" class="btn primary" @click="addExamForCourse">
          <Icon name="exam" :size="16" />
          记一场该课程的考试
        </button>
      </template>
    </Sheet>
  </div>
</template>
