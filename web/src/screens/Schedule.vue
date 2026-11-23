<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import Icon from '../components/Icon.vue'
import { useClock } from '../lib/clock'
import { useHeadCollapse } from '../lib/head'
import { courseTone, minutes, splitDate } from '../lib/format'
import { autoScale, dayBoundsOf, placePartsOf, timeSlotsOf, TimelineLayout } from '../lib/timeline'

/**
 * 课表。
 *
 * 两套版式，跟原生 WeekScreen 的 `grid` 开关一致：
 *   竖屏 —— 一天一条时间轴（上面那条七日刻度选日子）；
 *   横屏 —— 整周网格，七列全覆盖，一屏看完，不用翻日子。
 * 判断用宽高比而不是断点：横过来就该看见整周，和屏幕有多宽无关。
 */
const props = defineProps({
  data: { type: Object, required: true },
  dark: Boolean,
})
const emit = defineEmits(['action'])

const week = computed(() => props.data.week || {})
const days = computed(() => props.data.weekDays || [])

/* ---------------- 跳周 ---------------- */

/**
 * 顶上那枚「第 N 周」是按钮，点开是全部周次的网格。
 *
 * 原来左右两个箭头只能一格一格挪：从第 3 周跳到第 15 周要点 12 下，
 * 中途还得盯着顶上看现在到第几周。桥接那边只有相对步进（stepWeek(delta)），
 * 所以跳转就是把差值一次发过去，原生自己 coerceIn 到合法区间。
 */
const weekNo = computed(() => Math.max(1, Number(week.value.no) || 1))
const totalWeeks = computed(() => Math.max(weekNo.value, Number(week.value.total) || weekNo.value))

/**
 * 「本周」= 今天所在的周，和「正在看第几周」是两件事。
 *
 * 快照里 `week.no` 是翻到的那一周，`week.todayNo` 才是今天在第几周。
 * 拿 no 当基准就会出洋相：翻到第 15 周（还没到），前面的周全被刷成灰的，
 * 看着像"都过了"，而真正本周在第 14 周那颗蓝点也没了 —— 所以基准只用 todayNo。
 */
const curWeek = computed(() => {
  const t = Number(week.value.todayNo) || 0
  return t > 0 ? t : weekNo.value
})
const weekOpen = ref(false)

function jumpTo(n) {
  weekOpen.value = false
  const delta = n - weekNo.value
  if (delta) emit('action', 'week', delta)
}

const pick = ref(Math.max(0, days.value.findIndex((d) => d.isToday)))
watch(days, (list) => {
  const i = list.findIndex((d) => d.isToday)
  if (i >= 0) pick.value = i
})

const day = computed(() => days.value[pick.value] || null)

const date = computed(() => splitDate(day.value?.date))
const isToday = computed(() => !!day.value?.isToday)

function total(list) {
  return list.reduce((s, l) => s + Math.max(1, Math.round((minutes(l.endTime) - minutes(l.startTime)) / 45)), 0)
}

/* ---------------- 横屏：整周网格 ---------------- */

const wide = ref(false)
function syncWide() {
  wide.value = window.innerWidth > window.innerHeight
}
onMounted(() => {
  syncWide()
  window.addEventListener('resize', syncWide)
  window.addEventListener('orientationchange', syncWide)
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', syncWide)
  window.removeEventListener('orientationchange', syncWide)
})

/** 会走的「现在」：15 秒一刷就够，只用来判断哪一节正在进行。 */
const { now } = useClock()

/** 页头折叠进度：挂到 --hdr，滚过 64px 标题缩到最小、学期副标题收没。 */
const hdr = useHeadCollapse()

/** 补上分钟字段：原生的 Lesson 自带 startMinute/endMinute，web 快照里只有 "08:00"。 */
const prepared = computed(() =>
  days.value.map((d) => ({
    ...d,
    lessons: (d.lessons || []).map((l) => ({
      ...l,
      startMinute: minutes(l.startTime),
      endMinute: minutes(l.endTime),
    })),
  })),
)

const allLessons = computed(() => prepared.value.flatMap((d) => d.lessons))

/*
 * 时间轴三件套，和原生 WeekGrid 一一对应：
 * bounds 负责「这一天从几点画到几点」，slots 负责把午休那种大空档压扁，
 * layout 负责把分钟换算成纵向比例，autoScale 负责「每分钟占多少像素」。
 */
const bounds = computed(() => dayBoundsOf(allLessons.value))
const slots = computed(() => timeSlotsOf(bounds.value, allLessons.value))
const layout = computed(() => new TimelineLayout(slots.value))
const scale = computed(() => autoScale(allLessons.value))

/**
 * 画布高度 = 每分钟像素 × 有效分钟数。
 *
 * 这一条就是"格子太小"的根：之前把 12 个节次等分一屏，横屏只有 800 高，
 * 摊到 12 行每行 60px，再塞两行字必然缩字号。现在高度由内容算出来，
 * 装不下就让整块上下滚 —— 和原生 verticalScroll 一个行为。
 */
const canvasH = computed(() => Math.max(240, Math.round(scale.value * layout.value.effectiveMinutes)))

/** 上午/下午分界（14:00），只有真的落在范围内才画。 */
const afternoonTop = computed(() => {
  const at = 14 * 60
  if (at <= bounds.value.start || at >= bounds.value.end) return null
  return Math.round(layout.value.fractionOf(at) * canvasH.value)
})

/** 左侧时间列：每节课标一行「开始 / 结束」，挤在一起就往下推（原生 TimeColumn 同款）。 */
const timeMarks = computed(() => {
  const byMinute = new Map()
  allLessons.value.forEach((l) => {
    const hit = byMinute.get(l.startMinute)
    if (!hit || l.endMinute < hit.endMinute) byMinute.set(l.startMinute, l)
  })
  const list = [...byMinute.values()].sort((a, b) => a.startMinute - b.startMinute)
  const h = canvasH.value
  const out = []
  let lastBottom = -Infinity
  list.forEach((l) => {
    // 原生按 26dp 一个时间块 + 8dp 最小间隔做碰撞消解
    const top = Math.max(layout.value.fractionOf(l.startMinute) * h, lastBottom + 8)
    if (top + 26 > h) return
    out.push({ key: `${l.startMinute}`, top, start: l.startTime, end: l.endTime })
    lastBottom = top + 26
  })
  return out
})

const todayIndex = computed(() => prepared.value.findIndex((d) => d.isToday))

/**
 * 某一天的课程块：按分钟定位，高度是「时间槽高度」的上限，内容少就矮。
 *
 * 原生 placeFraction 里 minHeight=0、maxHeight=槽高，卡片高度贴合文字 ——
 * 所以同一时长的课一定等高，短内容不会在卡里留一大片空白。
 */
function blocksOf(d) {
  const h = canvasH.value
  const { start, end } = bounds.value
  return d.lessons.map((l, i) => {
    const from = Math.max(start, Math.min(end, l.startMinute))
    const to = Math.max(start, Math.min(end, l.endMinute))
    const [a, b] = layout.value.rangeOf(from, to)
    return {
      key: `${d.date}-${i}-${l.startTime}`,
      lesson: l,
      top: Math.round(a * h),
      height: Math.round((b - a) * h),
      lines: placePartsOf(l.place),
      tone: courseTone(l.course),
      ongoing: now.value >= l.startMinute && now.value < l.endMinute && d.isToday,
    }
  })
}
</script>

<template>
  <div class="wrap stack" :class="{ 'is-wide': wide }">
    <header class="topbar page-head" :style="{ '--hdr': hdr }">
      <div class="grow">
        <div class="cap page-sub">{{ week.termLabel }}</div>
      </div>

      <!-- 周次：点开是整学期的周格，直接跳 -->
      <div class="week-pick">
        <button
          type="button"
          class="chip raised-sm press"
          :class="{ on: weekOpen }"
          aria-label="选择周次"
          @click="weekOpen = !weekOpen"
        >
          第 {{ weekNo }} 周
          <Icon
            name="chevron-down"
            :size="14"
            :style="{
              transform: weekOpen ? 'rotate(180deg)' : 'none',
              transition: 'transform .18s ease',
            }"
          />
        </button>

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
      </div>
    </header>

    <!-- 横屏：整周网格。七列全铺开，一屏就是一周 -->
    <section v-if="wide" class="week-card raised">
      <!-- 表头固定在画布外面：整块上下滚动时星期不会跟着滚走 -->
      <div class="week-head">
        <div class="wg-corner" />
        <div v-for="d in prepared" :key="`h-${d.date}`" class="wg-day" :class="{ today: d.isToday }">
          <span class="wd">{{ d.label }}</span>
          <span class="dd tabular">{{ splitDate(d.date).month }}/{{ splitDate(d.date).day }}</span>
        </div>
      </div>

      <div class="week-scroll">
        <div class="week-canvas" :style="{ height: `${canvasH}px`, '--time-col': '58px' }">
          <!-- 左侧时间列：开始 / 结束两行，锚在课程卡顶部 -->
          <div class="wg-times">
            <div v-for="t in timeMarks" :key="t.key" class="wg-mark" :style="{ top: `${t.top}px` }">
              <span>{{ t.start }}</span>
              <span>{{ t.end }}</span>
            </div>
          </div>

          <div
            v-for="(d, i) in prepared"
            :key="`c-${d.date}`"
            class="wg-col"
            :class="{ today: i === todayIndex }"
          >
            <!-- 上午/下午分界 -->
            <div v-if="afternoonTop !== null" class="wg-noon" :style="{ top: `${afternoonTop}px` }" />

            <div
              v-for="b in blocksOf(d)"
              :key="b.key"
              class="wg-block"
              :class="{ now: b.ongoing }"
              :style="{
                top: `${b.top}px`,
                maxHeight: `${b.height}px`,
                '--tone': `var(--c${b.tone})`,
              }"
            >
              <b>{{ b.lesson.course }}</b>
              <span v-for="(line, li) in b.lines" :key="li">{{ line }}</span>
            </div>
          </div>
        </div>
      </div>

      <div v-if="!allLessons.length" class="empty" style="padding: 30px 0">这一周没有排课</div>
    </section>

    <!-- 竖屏：一天一条时间轴 -->
    <template v-else>
      <!-- 一周七天做成一条凹槽条：日期是"刻度"，不做成七张卡片，否则和下面的课程卡抢层级 -->
      <div class="day-strip inset">
        <button
          v-for="(d, i) in days"
          :key="d.date"
          type="button"
          class="day-cell"
          :class="{ on: i === pick, today: d.isToday }"
          @click="pick = i"
        >
          <span class="wd">{{ d.label.replace('周', '') }}</span>
          <span class="dd tabular">{{ splitDate(d.date).day }}</span>
          <i v-if="d.lessons && d.lessons.length" class="dot" />
        </button>
      </div>

      <section class="card raised">
        <div class="card-head">
          <div>
            <h2 class="h3">{{ date.month }}月{{ date.day }}日 · {{ day?.label }}</h2>
            <div class="cap-3" style="margin-top: 4px">
              {{ day?.lessons?.length || 0 }} 节 · 约 {{ total(day?.lessons || []) }} 课时
            </div>
          </div>
          <span v-if="isToday" class="badge soft">今天</span>
        </div>

        <div v-if="day?.lessons?.length" class="list">
          <div v-for="(l, i) in day.lessons" :key="i" class="lesson">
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
          </div>
        </div>
        <div v-else class="empty">
          <Icon name="calendar" :size="26" style="color: var(--ink-3)" />
          <div style="margin-top: 8px">这天没有课</div>
        </div>
      </section>
    </template>
  </div>
</template>
