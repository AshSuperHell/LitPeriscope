<script setup>
import { computed, ref } from 'vue'
import Icon from '../components/Icon.vue'
import { scoreTone } from '../lib/format'

const props = defineProps({
  data: { type: Object, required: true },
  dark: Boolean,
})
defineEmits(['action'])

const query = ref('')
const term = ref('')

const terms = computed(() => props.data.grades?.terms || [])
const options = computed(() => {
  if (props.data.termOptions?.length) return props.data.termOptions
  return [{ code: '', label: '全部学期' }, ...terms.value.map((t) => ({ code: t.name, label: t.label }))]
})

const picked = computed(() => (term.value ? terms.value.find((t) => t.name === term.value) : null))

const items = computed(() => {
  const base = picked.value ? picked.value.items : terms.value.flatMap((t) => t.items)
  const q = query.value.trim()
  return q ? base.filter((i) => i.course.includes(q)) : base
})

const stat = computed(() => {
  if (picked.value) return picked.value.stat || {}
  return props.data.grades?.stat || props.data.stats || {}
})

function fmt(v, digits = 1) {
  if (v == null || Number.isNaN(v)) return '—'
  return Number(v).toFixed(digits).replace(/\.0$/, '')
}
</script>

<template>
  <div class="wrap stack">
    <div class="grid-4">
      <div class="kpi raised-sm">
        <span class="num">{{ stat.courses ?? 0 }}</span>
        <span class="cap-3">门数</span>
      </div>
      <div class="kpi raised-sm">
        <span class="num">{{ fmt(stat.credit) }}</span>
        <span class="cap-3">学分</span>
      </div>
      <div class="kpi raised-sm">
        <span class="num">{{ fmt(stat.avg) }}</span>
        <span class="cap-3">加权均分</span>
      </div>
      <div class="kpi raised-sm kpi--gpa">
        <span class="num">{{ fmt(stat.gpa, 2) }}</span>
        <span class="cap-3">GPA</span>
      </div>
    </div>

    <div class="search inset">
      <Icon name="search" :size="18" style="color: var(--ink-3)" />
      <input v-model="query" type="search" placeholder="搜索课程" enterkeyhint="search" />
      <button v-if="query" v-ripple type="button" class="clear" @click="query = ''">
        <Icon name="chevron-left" :size="16" style="transform: rotate(90deg)" />
      </button>
    </div>

    <div class="scroll-x">
      <button
        v-for="o in options"
        :key="o.code"
        v-ripple
        type="button"
        class="chip press"
        :class="term === o.code ? 'on raised-sm' : 'inset-sm'"
        @click="term = o.code"
      >
        <Icon v-if="term === o.code" name="check" :size="13" class="chip-check" />
        {{ o.label }}
      </button>
    </div>

    <section class="card raised grades-card">
      <div class="card-head">
        <h2 class="h3">课程成绩</h2>
        <span class="cap-3">{{ items.length }} 门</span>
      </div>

      <div v-if="items.length" class="list m3-seg-list grades-list">
        <div class="grade-head">
          <span class="grow">课程</span>
          <span class="gc">学分</span>
          <span class="gc">绩点</span>
          <span class="gc gc-score">分数</span>
        </div>
        <div v-for="(c, i) in items" :key="i" class="grade-row m3-seg-item">
          <div class="grow" style="min-width: 0">
            <div class="lesson-name ellipsis">{{ c.course }}</div>
          </div>
          <span class="gc tabular">{{ c.credit ?? '—' }}</span>
          <span class="gc tabular" :class="{ muted: c.gp == null }">{{ c.gp != null ? fmt(c.gp, 1) : '—' }}</span>
          <span class="gc gc-score score" :class="scoreTone(c.score)">{{ c.scoreText || fmt(c.score) }}</span>
        </div>
      </div>
      <div v-else class="empty">{{ query ? '没有匹配的课程' : '这个学期还没有成绩' }}</div>
    </section>
  </div>
</template>
