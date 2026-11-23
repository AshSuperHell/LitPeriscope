<script setup>
import { computed } from 'vue'
import DetailPage from '../../components/DetailPage.vue'
import Icon from '../../components/Icon.vue'
import Switch from '../../components/Switch.vue'
import DockIcon from '../../components/DockIcon.vue'

/**
 * 界面设置：个性化 + 页面设置。
 *
 * 和原生一样只保留亮/暗一个开关：拟态的层级靠光影，换配色只会把影子搅乱，
 * 那不是"换皮肤"，是"换材质"。
 */
const props = defineProps({
  data: { type: Object, required: true },
  dark: Boolean,
})

const user = computed(() => props.data.user || {})
const nav = computed(() => props.data.nav || [])

const fonts = computed(() => props.data.fontScaleName || 'Large')
const fontsList = [
  { id: 'Normal', label: '标准' },
  { id: 'Large', label: '大' },
  { id: 'Larger', label: '特大' },
]

defineEmits(['close', 'action'])

const themes = [
  { id: 'Light', label: '浅色' },
  { id: 'Dark', label: '深色' },
  { id: 'System', label: '跟随系统' },
]
const themeMode = computed(() => props.data.themeMode || (props.dark ? 'Dark' : 'Light'))
</script>

<template>
  <DetailPage title="界面" @close="$emit('close')">
    <section class="card raised">
      <div class="card-head">
        <h2 class="h3">个性化</h2>
      </div>

      <div class="row between" style="margin-bottom: 10px">
        <div class="row" style="gap: 12px">
          <div class="icon-box inset-sm"><Icon :name="themeMode === 'Dark' ? 'moon' : 'sun'" :size="18" /></div>
          <div class="lesson-name">主题</div>
        </div>
      </div>
      <div class="seg inset-sm">
        <button
          v-for="t in themes"
          :key="t.id"
          type="button"
          :class="{ on: themeMode === t.id }"
          @click="$emit('action', 'theme-mode', t.id)"
        >
          {{ t.label }}
        </button>
      </div>

      <div class="divider" />

      <div class="row between" style="margin-bottom: 10px">
        <div class="lesson-name">字号</div>
        <span class="cap-3">{{ { Normal: '100%', Large: '115%', Larger: '130%' }[fonts] }}</span>
      </div>
      <div class="seg inset-sm">
        <button
          v-for="f in fontsList"
          :key="f.id"
          type="button"
          :class="{ on: fonts === f.id }"
          @click="$emit('action', 'font', f.id)"
        >
          {{ f.label }}
        </button>
      </div>

      <div class="divider" />

      <div class="row between">
        <div class="lesson-name">震动反馈</div>
        <Switch :on="!!user.haptics" @toggle="$emit('action', 'haptics', !user.haptics)" />
      </div>
    </section>

    <section class="card raised">
      <div class="card-head">
        <h2 class="h3">页面设置</h2>
      </div>

      <div class="field-label" style="padding-left: 2px; margin-bottom: 6px">导航栏</div>
      <div class="list">
        <div v-for="(t, i) in nav" :key="t.id" class="list-row nav-row">
          <div class="icon-box inset-sm tint-slate"><DockIcon :name="t.id" :size="18" /></div>
          <div class="grow">
            <div class="lesson-name">{{ t.label }}</div>
            <div class="lesson-meta">{{ t.visible ? '显示在底栏' : '已隐藏 · 位置保留' }}</div>
          </div>
          <button
            type="button"
            class="icon-btn inset-sm nav-step"
            :disabled="i === 0"
            aria-label="上移"
            @click="$emit('action', 'nav-move', { id: t.id, up: true })"
          >
            <Icon name="chevron-up" :size="16" />
          </button>
          <button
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
        <button type="button" class="btn ghost press" style="height: 34px" @click="$emit('action', 'nav-reset')">
          恢复默认
        </button>
      </div>
    </section>
  </DetailPage>
</template>
