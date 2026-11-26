<script setup>
import { computed, ref } from 'vue'
import DockIcon from './DockIcon.vue'
import { LENS_MAP } from '../lib/lens-map'

const props = defineProps({
  tabs: { type: Array, required: true },
  modelValue: { type: String, required: true },
  progress: { type: Number, default: 0 },
  uiStyle: { type: String, default: 'm3e' },
})
const emit = defineEmits(['update:modelValue', 'tap'])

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

const bubbleStyle = computed(() => ({
  width: `calc((100% - 16px) / ${Math.max(1, props.tabs.length)})`,
  transform: `translate3d(${props.progress * 100}%, 0, 0)`,
}))

const isNeo = computed(() => props.uiStyle === 'neo')
const filterId = `lg-${Math.random().toString(36).slice(2, 8)}`
const mapUrl = ref(LENS_MAP)
</script>

<template>
  <div class="dock-wrap">
    <nav class="dock">
      <template v-if="isNeo">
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

        <span class="dock-warp" :style="{ filter: `url(#${filterId})` }" aria-hidden="true" />
        <span class="dock-bubble" :style="bubbleStyle" aria-hidden="true" />
      </template>

      <button
        v-for="t in tabs"
        :key="t.id"
        type="button"
        class="dock-item press"
        :class="{ on: modelValue === t.id }"
        :style="isNeo ? { '--accent': accentOf(t.id) } : null"
        @click="choose(t.id)"
      >
        <span v-ripple="!isNeo" class="dock-ico">
          <span v-if="!isNeo" class="m3-nav-pill" aria-hidden="true" />
          <DockIcon :name="t.id" :size="22" />
        </span>
        <span class="dock-label">{{ t.label }}</span>
      </button>
    </nav>
  </div>
</template>
