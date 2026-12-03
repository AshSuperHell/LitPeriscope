<script setup>
import { computed } from 'vue'
import DetailPage from '../../components/DetailPage.vue'
import Icon from '../../components/Icon.vue'
import Switch from '../../components/Switch.vue'
import DockIcon from '../../components/DockIcon.vue'

/**
 * 主页与课表布局：概览卡片排布、底部导航栏、课表默认视图。
 */
const props = defineProps({
  data: { type: Object, required: true },
})

defineEmits(['close', 'action'])

const nav = computed(() => props.data.nav || [])
const overview = computed(() => props.data.overview || [])
const ui = computed(() => props.data.ui || {})

const scheduleViewMode = computed(() => (ui.value.scheduleViewMode === 'day' ? 'day' : 'week'))
const scheduleDays = computed(() => (Number(ui.value.scheduleDays) === 7 ? 7 : 5))

const scheduleViews = [
  { id: 'week', label: '整周课表' },
  { id: 'day', label: '单日时间轴' },
]

const scheduleDaysList = [
  { id: 5, label: '五天（周一至周五）' },
  { id: 7, label: '七天（含周末）' },
]

function sectionIcon(id) {
  switch (id) {
    case 'timeline':
      return 'clock'
    case 'card':
      return 'wallet'
    case 'grades':
      return 'chart'
    case 'bath':
      return 'droplet'
    case 'checkin':
      return 'pin'
    case 'exams':
      return 'exam'
    case 'semester':
      return 'calendar'
    case 'week':
      return 'book'
    default:
      return 'home'
  }
}
</script>

<template>
  <DetailPage title="主页与课表布局" @close="$emit('close')">
    <div class="group-label">概览卡片排布</div>
    <section class="card raised seg-section">
      <div class="list m3-seg-list">
        <div v-for="(s, i) in overview" :key="s.id" class="list-row nav-row m3-seg-item">
          <div class="icon-box inset-sm tint-blue"><Icon :name="sectionIcon(s.id)" :size="18" /></div>
          <div class="grow">
            <div class="lesson-name">{{ s.label }}</div>
            <div class="lesson-meta">{{ s.visible ? '显示在概览页' : '已隐藏 · 位置保留' }}</div>
          </div>
          <button
            v-ripple
            type="button"
            class="icon-btn inset-sm nav-step"
            :disabled="i === 0"
            aria-label="上移"
            @click="$emit('action', 'overview-move', { id: s.id, up: true })"
          >
            <Icon name="chevron-up" :size="16" />
          </button>
          <button
            v-ripple
            type="button"
            class="icon-btn inset-sm nav-step"
            :disabled="i === overview.length - 1"
            aria-label="下移"
            @click="$emit('action', 'overview-move', { id: s.id, up: false })"
          >
            <Icon name="chevron-down" :size="16" />
          </button>
          <Switch
            v-if="s.canHide"
            :on="s.visible"
            @toggle="$emit('action', 'overview-visible', { id: s.id, visible: !s.visible })"
          />
          <span v-else class="badge soft">固定</span>
        </div>
      </div>
      <p class="cap-3" style="margin: 10px 0 0; line-height: 1.55">
        「校园卡余额」与「寝室电费」相邻时并列显示在表盘右侧；「澡堂用水码」与「智能查寝」相邻时自动合并为双列瓷砖。
      </p>
      <div class="row between" style="margin-top: 10px">
        <span class="cap-3">{{ overview.filter((s) => s.visible).length }} 张卡片显示中</span>
        <button v-ripple type="button" class="btn ghost press" style="height: 34px" @click="$emit('action', 'overview-reset')">
          恢复默认
        </button>
      </div>
    </section>

    <div class="group-label">底部导航栏</div>
    <section class="card raised seg-section">
      <div class="list m3-seg-list">
        <div v-for="(t, i) in nav" :key="t.id" class="list-row nav-row m3-seg-item">
          <div class="icon-box inset-sm tint-slate"><DockIcon :name="t.id" :size="18" /></div>
          <div class="grow">
            <div class="lesson-name">{{ t.label }}</div>
            <div class="lesson-meta">{{ t.visible ? '显示在底栏' : '已隐藏 · 位置保留' }}</div>
          </div>
          <button
            v-ripple
            type="button"
            class="icon-btn inset-sm nav-step"
            :disabled="i === 0"
            aria-label="上移"
            @click="$emit('action', 'nav-move', { id: t.id, up: true })"
          >
            <Icon name="chevron-up" :size="16" />
          </button>
          <button
            v-ripple
            type="button"
            class="icon-btn inset-sm nav-step"
            :disabled="i === nav.length - 1"
            aria-label="下移"
            @click="$emit('action', 'nav-move', { id: t.id, up: false })"
          >
            <Icon name="chevron-down" :size="16" />
          </button>
          <Switch v-if="t.canHide" :on="t.visible" @toggle="$emit('action', 'nav-visible', { id: t.id, visible: !t.visible })" />
          <span v-else class="badge soft">固定</span>
        </div>
      </div>
      <div class="row between" style="margin-top: 12px">
        <span class="cap-3">{{ nav.filter((t) => t.visible).length }} 页在导航中</span>
        <button v-ripple type="button" class="btn ghost press" style="height: 34px" @click="$emit('action', 'nav-reset')">
          恢复默认
        </button>
      </div>
    </section>

    <div class="group-label">课表显示</div>
    <section class="card raised">
      <div class="row between" style="margin-bottom: 10px">
        <div class="lesson-name">竖屏默认视图</div>
        <span class="cap-3">{{ scheduleViewMode === 'week' ? '整周' : '单日' }}</span>
      </div>
      <div class="seg inset-sm">
        <button
          v-for="v in scheduleViews"
          :key="v.id"
          v-ripple
          type="button"
          :class="{ on: scheduleViewMode === v.id }"
          @click="$emit('action', 'schedule-view', v.id)"
        >
          <Icon v-if="scheduleViewMode === v.id" name="check" :size="14" class="seg-check" />
          {{ v.label }}
        </button>
      </div>

      <div class="divider" />

      <div class="row between" style="margin-bottom: 10px">
        <div class="lesson-name">每周显示天数</div>
        <span class="cap-3">{{ scheduleDays === 7 ? '七天' : '五天' }}</span>
      </div>
      <div class="seg inset-sm">
        <button
          v-for="d in scheduleDaysList"
          :key="d.id"
          v-ripple
          type="button"
          :class="{ on: scheduleDays === d.id }"
          @click="$emit('action', 'schedule-days', d.id)"
        >
          <Icon v-if="scheduleDays === d.id" name="check" :size="14" class="seg-check" />
          {{ d.label }}
        </button>
      </div>
    </section>
  </DetailPage>
</template>
