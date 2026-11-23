<script setup>
import { computed, ref } from 'vue'
import DockIcon from './DockIcon.vue'
import { LENS_MAP } from '../lib/lens-map'

/**
 * 悬浮 dock —— 液态玻璃，滤镜照抄 liquid-glass-react。
 *
 * 结构（顺序 = 层级）：
 *   .dock-warp   玻璃本体：backdrop 取样 + SVG 位移滤镜（边缘折射）
 *   .dock-bubble 会移动的磨砂小片
 *   .dock-item   图标与文字
 *   ::before/::after  两道 1.5px 边环（mask 挖空中间，只剩一圈）
 *
 * 两个必须注意的点，改之前先看：
 *  1. `.dock` 不能加 isolation，边环也不能用 mix-blend-mode ——
 *     两者都会把这一层变成隔离组，backdrop-filter 随即取不到背后的画面，
 *     表现是"玻璃一点不糊、内容清晰穿过"。
 *  2. 位移强度是按元素宽度定的：原版那块卡只有 270px 宽、用 -100，
 *     dock 620px 要按比例放大，否则相对强度只剩一半，看着像没效果。
 */
const props = defineProps({
  tabs: { type: Array, required: true },
  modelValue: { type: String, required: true },
  /**
   * 当前页的浮点位置：3 是"落在第 4 页"，3.42 是"从第 4 页往第 5 页拖了 42%"。
   * 磨砂小片按它平移，手指到哪它到哪，不是过半页才跳。
   */
  progress: { type: Number, default: 0 },
})
const emit = defineEmits(['update:modelValue', 'tap'])

/**
 * 每页一个色相：蓝 / 青 / 橙 / 紫 / 红。
 *
 * 设置页原来是石板灰（#5B6472）：点亮时图标、文字和底下那圈泛光全是这个色，
 * 在浅底上看着就是"一坨黑"，和另外四个色相不是一个体系。换成红之后五个色
 * 都落在同一档明度上，选中哪一页一眼就能从底栏里挑出来。
 */
const ACCENT = {
  overview: '#3B6DF6',
  schedule: '#12A594',
  exam: '#E8863C',
  grades: '#7C5CE0',
  settings: '#E5484D',
}

function accentOf(id) {
  return ACCENT[id] || 'var(--primary)'
}

function choose(id) {
  if (id === props.modelValue) {
    emit('tap', id)
    return
  }
  emit('update:modelValue', id)
  emit('tap', id)
}

/** 磨砂小片的宽度 = 一格；位移按 progress 换算成自己的百分比 */
const bubbleStyle = computed(() => ({
  width: `calc((100% - 16px) / ${Math.max(1, props.tabs.length)})`,
  transform: `translate3d(${props.progress * 100}%, 0, 0)`,
}))

/**
 * 滤镜 id 必须唯一：设置页里也会渲染一份（二级页的返回栈），
 * 两个同 id 的 filter 会让先出现的那份失效。
 */
const filterId = `lg-${Math.random().toString(36).slice(2, 8)}`
const mapUrl = ref(LENS_MAP)
</script>

<template>
  <div class="dock-wrap">
    <nav class="dock">
      <!--
        位移滤镜，逐行照抄参考实现：
        feImage 载入位移图 → 取亮度当边缘强度 → 三个通道各用不同 scale 折一次
        → 分色 → screen 合回去（色散彩边）→ 只保留边缘 → 中间叠回原图。
      -->
      <svg class="dock-filter" aria-hidden="true">
        <defs>
          <filter
            :id="filterId"
            x="-35%"
            y="-35%"
            width="170%"
            height="170%"
            color-interpolation-filters="sRGB"
          >
            <feImage
              :href="mapUrl"
              x="0"
              y="0"
              width="100%"
              height="100%"
              preserveAspectRatio="xMidYMid slice"
              result="DISPLACEMENT_MAP"
            />

            <feColorMatrix
              in="DISPLACEMENT_MAP"
              type="matrix"
              result="EDGE_INTENSITY"
              values="0.3 0.3 0.3 0 0
                      0.3 0.3 0.3 0 0
                      0.3 0.3 0.3 0 0
                      0 0 0 1 0"
            />
            <feComponentTransfer in="EDGE_INTENSITY" result="EDGE_MASK">
              <feFuncA type="discrete" tableValues="0 0.1 1" />
            </feComponentTransfer>

            <feOffset in="SourceGraphic" dx="0" dy="0" result="CENTER_ORIGINAL" />

            <feDisplacementMap
              in="SourceGraphic"
              in2="DISPLACEMENT_MAP"
              scale="-240"
              xChannelSelector="R"
              yChannelSelector="B"
              result="RED_DISPLACED"
            />
            <feColorMatrix
              in="RED_DISPLACED"
              type="matrix"
              result="RED_CHANNEL"
              values="1 0 0 0 0
                      0 0 0 0 0
                      0 0 0 0 0
                      0 0 0 1 0"
            />

            <feDisplacementMap
              in="SourceGraphic"
              in2="DISPLACEMENT_MAP"
              scale="-254"
              xChannelSelector="R"
              yChannelSelector="B"
              result="GREEN_DISPLACED"
            />
            <feColorMatrix
              in="GREEN_DISPLACED"
              type="matrix"
              result="GREEN_CHANNEL"
              values="0 0 0 0 0
                      0 1 0 0 0
                      0 0 0 0 0
                      0 0 0 1 0"
            />

            <feDisplacementMap
              in="SourceGraphic"
              in2="DISPLACEMENT_MAP"
              scale="-268"
              xChannelSelector="R"
              yChannelSelector="B"
              result="BLUE_DISPLACED"
            />
            <feColorMatrix
              in="BLUE_DISPLACED"
              type="matrix"
              result="BLUE_CHANNEL"
              values="0 0 0 0 0
                      0 0 0 0 0
                      0 0 1 0 0
                      0 0 0 1 0"
            />

            <feBlend in="GREEN_CHANNEL" in2="BLUE_CHANNEL" mode="screen" result="GB_COMBINED" />
            <feBlend in="RED_CHANNEL" in2="GB_COMBINED" mode="screen" result="RGB_COMBINED" />
            <feGaussianBlur in="RGB_COMBINED" stdDeviation="0.3" result="ABERRATED_BLURRED" />
            <feComposite in="ABERRATED_BLURRED" in2="EDGE_MASK" operator="in" result="EDGE_ABERRATION" />

            <feComponentTransfer in="EDGE_MASK" result="INVERTED_MASK">
              <feFuncA type="table" tableValues="1 0" />
            </feComponentTransfer>
            <feComposite in="CENTER_ORIGINAL" in2="INVERTED_MASK" operator="in" result="CENTER_CLEAN" />
            <feComposite in="EDGE_ABERRATION" in2="CENTER_CLEAN" operator="over" />
          </filter>
        </defs>
      </svg>

      <!-- 玻璃本体：backdrop 取样 + 位移滤镜。边环压在它上面，所以边不被掰弯 -->
      <span class="dock-warp" :style="{ filter: `url(#${filterId})` }" aria-hidden="true" />

      <!-- 会移动的那枚磨砂小片 -->
      <span class="dock-bubble" :style="bubbleStyle" aria-hidden="true" />

      <button
        v-for="t in tabs"
        :key="t.id"
        type="button"
        class="dock-item press"
        :class="{ on: modelValue === t.id }"
        :style="{ '--accent': accentOf(t.id) }"
        @click="choose(t.id)"
      >
        <span class="dock-ico"><DockIcon :name="t.id" :size="22" /></span>
        <span>{{ t.label }}</span>
      </button>
    </nav>
  </div>
</template>
