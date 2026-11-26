<script setup>
import { computed, ref, watch } from 'vue'
import Icon from '../components/Icon.vue'
import Sheet from '../components/Sheet.vue'
import { splitDate } from '../lib/format'
import * as B from '../lib/bridge'

const props = defineProps({
  data: { type: Object, required: true },
  dark: Boolean,
  prefillCourse: { type: Object, default: null },
})
const emit = defineEmits(['action'])

const terms = computed(() => props.data.examTerms || [])
const selected = computed(() => props.data.examTerm || '')

const all = computed(() => {
  const list = [...(props.data.exams || [])]
  return list.sort(
    (a, b) =>
      String(a.date).localeCompare(String(b.date)) ||
      String(a.startTime).localeCompare(String(b.startTime)) ||
      String(a.course).localeCompare(String(b.course)),
  )
})

const shown = computed(() => (selected.value ? all.value.filter((e) => (e.term || '') === selected.value) : all.value))

const groups = computed(() => {
  const map = new Map()
  for (const e of shown.value) {
    const key = e.term || ''
    if (!map.has(key)) map.set(key, [])
    map.get(key).push(e)
  }
  // 学期倒序：最近的学期在最上面
  return [...map.entries()].sort((a, b) => String(b[0]).localeCompare(String(a[0])))
})

/** 课表里出现过的课程名，用作"少打字"的候选。 */
const courseOptions = computed(() => {
  const set = new Set()
  for (const d of props.data.weekDays || []) for (const l of d.lessons || []) if (l.course) set.add(l.course)
  for (const e of props.data.exams || []) if (e.course) set.add(e.course)
  return [...set].sort().slice(0, 14)
})

/** 可选的学期（去掉「全部学期」那一项）。 */
const termOptions = computed(() => terms.value.filter((t) => t.code))

function daysLeft(iso) {
  const today = props.data.today?.date
  if (!iso || !today) return null
  const d = new Date(`${iso}T00:00:00`)
  const t = new Date(`${today}T00:00:00`)
  return Math.round((d - t) / 86400000)
}

function statusText(iso) {
  const n = daysLeft(iso)
  if (n == null) return ''
  if (n < 0) return '已结束'
  if (n === 0) return '今天'
  if (n <= 7) return `${n} 天后`
  return ''
}

const WEEK_SHORT = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']

function weekShort(iso) {
  if (!iso) return ''
  return WEEK_SHORT[(new Date(`${iso}T00:00:00`).getDay() + 6) % 7]
}

function termName(code) {
  return terms.value.find((t) => t.code === code)?.label || code || '本学期'
}

/* ---------------- 表单 ---------------- */

const open = ref(false)
const editing = ref(null)
const form = ref({
  id: '',
  course: '',
  term: '',
  date: '',
  start: '09:00',
  end: '11:00',
  place: '',
  seat: '',
  note: '',
})
const error = ref('')
const confirming = ref(false)

function isoShift(iso, days) {
  const d = new Date(`${iso || new Date().toISOString().slice(0, 10)}T00:00:00`)
  d.setDate(d.getDate() + days)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

function add(courseName = '') {
  editing.value = null
  confirming.value = false
  error.value = ''
  form.value = {
    id: '',
    course: typeof courseName === 'string' ? courseName : '',
    // 学期取"当前学期"而不是当前筛选：正在翻旧学期的人忽然记一场，多半是给本学期记的
    term: props.data.week?.termCode || '',
    date: isoShift(props.data.today?.date, 7),
    start: '09:00',
    end: '11:00',
    place: '',
    seat: '',
    note: '期末',
  }
  open.value = true
}

watch(
  () => props.prefillCourse,
  (val) => {
    if (!val || !val.course) return
    add(val.course)
    emit('action', 'exam-prefill-clear')
  },
  { immediate: true },
)

function edit(exam) {
  editing.value = exam
  confirming.value = false
  error.value = ''
  form.value = {
    id: exam.id || '',
    course: exam.course || '',
    term: exam.term || '',
    date: exam.date || '',
    start: exam.startTime || '09:00',
    end: exam.endTime || '11:00',
    place: exam.place === '待定' ? '' : exam.place || '',
    seat: String(exam.seat || '').replace(/^座位\s*/, ''),
    note: exam.note || '',
  }
  open.value = true
}

/** 前端先拦一遍，省一次跨桥往返；原生会用 ManualExam.validate 再拦一遍，规则以那边为准。 */
function check() {
  const f = form.value
  if (!f.course.trim()) return '课程名不能为空'
  if (!f.date) return '请选择日期'
  if (!f.start || !f.end) return '请选择开始与结束时间'
  if (f.end <= f.start) return '结束时间要晚于开始时间'
  return ''
}

function save() {
  const problem = check()
  if (problem) {
    error.value = problem
    return
  }
  const f = form.value
  emit('action', 'exam-save', {
    id: f.id,
    course: f.course.trim(),
    term: f.term,
    date: f.date,
    start: f.start,
    end: f.end,
    place: f.place.trim(),
    seat: f.seat.trim(),
    note: f.note.trim(),
  })
  open.value = false
  B.haptic('tap')
}

function remove() {
  if (!confirming.value) {
    confirming.value = true
    return
  }
  emit('action', 'exam-delete', form.value.id)
  open.value = false
  B.haptic('long')
}
</script>

<template>
  <div class="wrap stack">
    <!--
      学期横滑条与「添加考试」同一行：加号跟胶囊等高、贴在最右侧，
      既不占一行，也不会在只有单个学期时消失。
    -->
    <div class="exam-terms">
      <div class="scroll-x grow">
        <button
          v-for="t in terms"
          :key="t.code"
          v-ripple
          type="button"
          class="chip inset-sm press"
          :class="{ on: selected === t.code }"
          @click="$emit('action', 'exam-term', t.code)"
        >
          <Icon v-if="selected === t.code" name="check" :size="13" class="chip-check" />
          {{ t.label }}
        </button>
      </div>
      <!-- 手动考试只存本地，不依赖登录态：只读浏览时也要能记 -->
      <button v-ripple type="button" class="icon-btn exam-add raised-sm press" aria-label="添加考试" @click="add()">
        <Icon name="plus" :size="17" />
      </button>
    </div>

    <div v-if="shown.length" class="stack" style="gap: 12px">
      <template v-for="g in groups" :key="g[0]">
        <div class="term-head">{{ termName(g[0]) }}</div>
        <div class="m3-seg-list exam-group-list">
          <section
            v-for="e in g[1]"
            :key="e.id || `${e.date}|${e.startTime}|${e.course}`"
            v-ripple="!!e.manual"
            class="card raised exam-card m3-seg-item"
            :class="{ press: e.manual }"
            @click="e.manual && edit(e)"
          >
            <div
              class="exam-date"
              :class="{
                soon: daysLeft(e.date) != null && daysLeft(e.date) >= 0 && daysLeft(e.date) <= 7,
                past: daysLeft(e.date) != null && daysLeft(e.date) < 0,
              }"
            >
              <span class="m">{{ splitDate(e.date).month }}月</span>
              <span class="d">{{ splitDate(e.date).day }}</span>
              <span class="w">{{ weekShort(e.date) }}</span>
            </div>

            <div class="grow" style="min-width: 0">
              <div class="row" style="gap: 8px">
                <span class="lesson-name ellipsis grow">{{ e.course }}</span>
                <span v-if="e.manual" class="badge soft">手动</span>
              </div>

              <div class="cap-3" style="margin-top: 5px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">
                <span v-if="e.note" style="color: var(--primary); font-weight: 700">{{ e.note }} · </span>
                {{ e.startTime }}–{{ e.endTime }} · {{ e.place || '待定' }}
              </div>

              <div v-if="e.seat || e.week" class="cap-3" style="margin-top: 2px">
                {{ [e.seat, e.week].filter(Boolean).join(' · ') }}
              </div>
            </div>

            <span v-if="statusText(e.date)" class="exam-status" :class="{ soon: daysLeft(e.date) >= 0 && daysLeft(e.date) <= 7 }">
              {{ statusText(e.date) }}
            </span>
          </section>
        </div>
      </template>
    </div>

    <section v-else class="card raised">
      <div class="empty">
        <Icon name="exam" :size="26" style="color: var(--ink-3)" />
        <div style="margin-top: 8px">暂无考试安排</div>
        <button v-if="!selected" v-ripple type="button" class="btn primary" style="margin-top: 16px" @click="add()">
          手动添加考试
        </button>
      </div>
    </section>

    <!-- M3E 悬浮按钮：手动记考试 -->
    <button v-ripple type="button" class="m3-fab press" aria-label="添加考试" @click="add()">
      <Icon name="plus" :size="24" />
    </button>

    <Sheet
      v-if="open"
      :title="editing ? '编辑考试' : '添加考试'"
      @close="open = false"
    >
      <div class="form">
        <label class="field">
          <span class="field-label">课程</span>
          <input v-model="form.course" class="field-input inset-sm" placeholder="例如：数据结构与算法" maxlength="40" />
        </label>

        <div v-if="courseOptions.length" class="chips-row">
          <button
            v-for="c in courseOptions"
            :key="c"
            v-ripple
            type="button"
            class="chip inset-sm press"
            :class="{ on: form.course === c }"
            @click="form.course = c"
          >
            <Icon v-if="form.course === c" name="check" :size="13" class="chip-check" />
            {{ c }}
          </button>
        </div>

        <div v-if="termOptions.length > 1" class="field">
          <span class="field-label">学期</span>
          <div class="chips-row">
            <button
              v-for="t in termOptions"
              :key="t.code"
              v-ripple
              type="button"
              class="chip inset-sm press"
              :class="{ on: form.term === t.code }"
              @click="form.term = t.code"
            >
              <Icon v-if="form.term === t.code" name="check" :size="13" class="chip-check" />
              {{ t.label }}
            </button>
          </div>
        </div>

        <div class="cols-2" style="gap: 12px">
          <label class="field">
            <span class="field-label">日期</span>
            <input v-model="form.date" type="date" class="field-input inset-sm" />
          </label>
          <label class="field">
            <span class="field-label">考场</span>
            <input v-model="form.place" class="field-input inset-sm" placeholder="待定" maxlength="24" />
          </label>
        </div>

        <div class="cols-2" style="gap: 12px">
          <label class="field">
            <span class="field-label">开始</span>
            <input v-model="form.start" type="time" class="field-input inset-sm" />
          </label>
          <label class="field">
            <span class="field-label">结束</span>
            <input v-model="form.end" type="time" class="field-input inset-sm" />
          </label>
        </div>

        <div class="cols-2" style="gap: 12px">
          <label class="field">
            <span class="field-label">座位</span>
            <input v-model="form.seat" class="field-input inset-sm" placeholder="可不填" maxlength="12" />
          </label>
          <label class="field">
            <span class="field-label">备注</span>
            <input v-model="form.note" class="field-input inset-sm" placeholder="期末 / 补考" maxlength="8" />
          </label>
        </div>

        <p v-if="error" class="form-error">{{ error }}</p>
      </div>

      <template #foot>
        <button v-if="editing" v-ripple type="button" class="btn danger" @click="remove">
          <Icon name="trash" :size="16" />
          {{ confirming ? '确认删除' : '删除' }}
        </button>
        <span class="grow" />
        <button v-ripple type="button" class="btn ghost" @click="open = false">取消</button>
        <button v-ripple type="button" class="btn primary" @click="save">保存</button>
      </template>
    </Sheet>
  </div>
</template>
