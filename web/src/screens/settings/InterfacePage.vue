<script setup>
import { computed } from 'vue'
import DetailPage from '../../components/DetailPage.vue'
import Icon from '../../components/Icon.vue'
import Switch from '../../components/Switch.vue'

/**
 * 外观与显示：外观风格（M3E / Neo）+ 动态取色 + 主题字号 + 震动反馈。
 */
const props = defineProps({
  data: { type: Object, required: true },
  dark: Boolean,
})

const emit = defineEmits(['close', 'action'])

const user = computed(() => props.data.user || {})
const ui = computed(() => props.data.ui || {})

const uiStyle = computed(() => (ui.value.style === 'Neo' ? 'Neo' : 'M3E'))
const isM3e = computed(() => uiStyle.value === 'M3E')
const dynamicColor = computed(() => ui.value.dynamicColor !== false)
const supportsDynamic = computed(() => ui.value.supportsDynamic !== false)
const seedColor = computed(() => ui.value.seedColor || 'GoogleBlue')
const amoled = computed(() => !!ui.value.amoled)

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
  <DetailPage title="外观与显示" @close="$emit('close')">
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

      <div class="row between">
        <div class="lesson-name">震动反馈</div>
        <Switch :on="!!user.haptics" @toggle="$emit('action', 'haptics', !user.haptics)" />
      </div>
    </section>
  </DetailPage>
</template>
