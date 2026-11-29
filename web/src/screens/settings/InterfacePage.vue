<script setup>
import { computed, ref, watch } from 'vue'
import DetailPage from '../../components/DetailPage.vue'
import Icon from '../../components/Icon.vue'
import Switch from '../../components/Switch.vue'
import DockIcon from '../../components/DockIcon.vue'

/**
 * 界面设置：外观风格（M3E / Neo）+ 动态取色 + 主题字号 + 称呼 + 课表视图 + 导航栏与概览卡片。
 */
const props = defineProps({
  data: { type: Object, required: true },
  dark: Boolean,
})

const emit = defineEmits(['close', 'action'])

const user = computed(() => props.data.user || {})
const nav = computed(() => props.data.nav || [])
const overview = computed(() => (props.data.overview || []).filter((s) => s.id !== 'card'))
const ui = computed(() => props.data.ui || {})

const nameMode = computed(() => (user.value.nameMode === 'Nick' ? 'Nick' : 'Real'))
const nicknameInput = ref(user.value.nickname || '')
watch(
  () => user.value.nickname,
  (v) => {
    nicknameInput.value = v || ''
  },
)

const nameModes = [
  { id: 'Real', label: '真实姓名' },
  { id: 'Nick', label: '自定义昵称' },
]

function commitNickname() {
  emit('action', 'nickname', nicknameInput.value.trim())
}

const uiStyle = computed(() => (ui.value.style === 'Neo' ? 'Neo' : 'M3E'))
const isM3e = computed(() => uiStyle.value === 'M3E')
const dynamicColor = computed(() => ui.value.dynamicColor !== false)
const supportsDynamic = computed(() => ui.value.supportsDynamic !== false)
const seedColor = computed(() => ui.value.seedColor || 'GoogleBlue')
const amoled = computed(() => !!ui.value.amoled)
const scheduleViewMode = computed(() => (ui.value.scheduleViewMode === 'day' ? 'day' : 'week'))
const scheduleDays = computed(() => (Number(ui.value.scheduleDays) === 7 ? 7 : 5))

const styles = [
  { id: 'M3E', label: 'Material 3 Expressive' },
  { id: 'Neo', label: '经典拟态' },
]

const seeds = [
  { id: 'GoogleBlue', label: 'Pixel 蓝', color: '#1A73E8' },
  { id: 'LitTeal', label: '洛理青绿', color: '#006B5B' },
  { id: 'ExpressiveViolet', label: 'Expressive 紫', color: '#6750A4' },
  { id: 'Coral', label: '暖珊瑚', color: '#C4512D' },
  { id: 'Amber', label: '琥珀金', color: '#8C5000' },
]

const scheduleViews = [
  { id: 'week', label: '整周课表' },
  { id: 'day', label: '单日时间轴' },
]

const scheduleDaysList = [
  { id: 5, label: '五天（周一至周五）' },
  { id: 7, label: '七天（含周末）' },
]

const fonts = computed(() => props.data.fontScaleName || 'Large')
const fontsList = [
  { id: 'Normal', label: '标准' },
  { id: 'Large', label: '大' },
  { id: 'Larger', label: '特大' },
]

const themes = [
  { id: 'Light', label: '浅色' },
  { id: 'Dark', label: '深色' },
  { id: 'System', label: '跟随系统' },
]
const themeMode = computed(() => props.data.themeMode || (props.dark ? 'Dark' : 'Light'))

function pickSeed(id) {
  if (dynamicColor.value && supportsDynamic.value) {
    emit('action', 'dynamic-color', false)
  }
  emit('action', 'seed-color', id)
}
</script>

<template>
  <DetailPage title="界面" @close="$emit('close')">
    <div class="group-label">外观与色彩</div>
    <section class="card raised">
      <div class="row between" style="margin-bottom: 10px">
        <div class="lesson-name">外观风格</div>
        <span class="cap-3">{{ isM3e ? 'M3 Expressive' : 'Neo' }}</span>
      </div>
      <div class="seg inset-sm">
        <button
          v-for="s in styles"
          :key="s.id"
          v-ripple
          type="button"
          :class="{ on: uiStyle === s.id }"
          @click="$emit('action', 'ui-style', s.id)"
        >
          <Icon v-if="uiStyle === s.id" name="check" :size="14" class="seg-check" />
          {{ s.label }}
        </button>
      </div>

      <template v-if="isM3e">
        <div class="divider" />

        <div class="row between">
          <div class="grow" style="min-width: 0">
            <div class="lesson-name">动态取色（Material You）</div>
            <div class="lesson-meta" style="margin-top: 2px">
              {{ supportsDynamic ? '跟随系统壁纸生成全套 Material 3 色板' : '需 Android 12 及以上系统，当前使用精选色板' }}
            </div>
          </div>
          <Switch
            :on="dynamicColor && supportsDynamic"
            @toggle="supportsDynamic && $emit('action', 'dynamic-color', !dynamicColor)"
          />
        </div>

        <div class="divider" />

        <div class="row between" style="margin-bottom: 10px">
          <div class="lesson-name">主题色板</div>
          <span class="cap-3">{{ dynamicColor && supportsDynamic ? '壁纸动态取色中' : seeds.find((s) => s.id === seedColor)?.label }}</span>
        </div>
        <div class="seed-swatches">
          <button
            v-for="s in seeds"
            :key="s.id"
            v-ripple
            type="button"
            class="seed-swatch press"
            :class="{ on: (!dynamicColor || !supportsDynamic) && seedColor === s.id }"
            :style="{ '--swatch': s.color }"
            :aria-label="s.label"
            :title="s.label"
            @click="pickSeed(s.id)"
          >
            <Icon
              v-if="(!dynamicColor || !supportsDynamic) && seedColor === s.id"
              name="check"
              :size="16"
              width="2.6"
            />
          </button>
        </div>

        <div class="divider" />

        <div class="row between">
          <div class="grow" style="min-width: 0">
            <div class="lesson-name">纯黑深色模式（AMOLED）</div>
            <div class="lesson-meta" style="margin-top: 2px">深色模式下将背景压至纯黑 #000000</div>
          </div>
          <Switch :on="amoled" @toggle="$emit('action', 'amoled', !amoled)" />
        </div>
      </template>
    </section>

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
          v-ripple
          type="button"
          :class="{ on: themeMode === t.id }"
          @click="$emit('action', 'theme-mode', t.id)"
        >
          <Icon v-if="themeMode === t.id" name="check" :size="14" class="seg-check" />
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
          v-ripple
          type="button"
          :class="{ on: fonts === f.id }"
          @click="$emit('action', 'font', f.id)"
        >
          <Icon v-if="fonts === f.id" name="check" :size="14" class="seg-check" />
          {{ f.label }}
        </button>
      </div>

      <div class="divider" />

      <div class="row between" style="margin-bottom: 10px">
        <div class="lesson-name">概览称呼</div>
        <span class="cap-3">{{ nameMode === 'Real' ? (user.realName || '真实姓名') : (user.nickname || '同学') }}</span>
      </div>
      <div class="seg inset-sm">
        <button
          v-for="m in nameModes"
          :key="m.id"
          v-ripple
          type="button"
          :class="{ on: nameMode === m.id }"
          @click="$emit('action', 'name-mode', m.id)"
        >
          <Icon v-if="nameMode === m.id" name="check" :size="14" class="seg-check" />
          {{ m.label }}
        </button>
      </div>
      <label v-if="nameMode === 'Nick'" class="field" style="margin-top: 10px">
        <span class="field-label">昵称</span>
        <input
          v-model="nicknameInput"
          class="field-input inset-sm"
          maxlength="20"
          placeholder="留空则显示「同学」"
          @change="commitNickname"
        />
      </label>

      <div class="divider" />

      <div class="row between">
        <div class="lesson-name">震动反馈</div>
        <Switch :on="!!user.haptics" @toggle="$emit('action', 'haptics', !user.haptics)" />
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

    <section class="card raised seg-section">
      <div class="card-head">
        <h2 class="h3">页面设置</h2>
      </div>

      <div class="field-label" style="padding-left: 2px; margin-bottom: 6px">导航栏</div>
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

      <div class="divider" />

      <div class="field-label" style="padding-left: 2px; margin-bottom: 6px">概览卡片</div>
      <div class="list m3-seg-list">
        <div v-for="(s, i) in overview" :key="s.id" class="list-row nav-row m3-seg-item">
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
      <div class="row between" style="margin-top: 12px">
        <span class="cap-3">{{ overview.filter((s) => s.visible).length }} 张卡片显示中</span>
        <button v-ripple type="button" class="btn ghost press" style="height: 34px" @click="$emit('action', 'overview-reset')">
          恢复默认
        </button>
      </div>
    </section>
  </DetailPage>
</template>
