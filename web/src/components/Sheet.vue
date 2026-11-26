<script setup>
import { onBeforeUnmount, onMounted } from 'vue'
import { pushBack, popBack } from '../lib/backstack'

/**
 * 底部表单。
 *
 * 用底部弹出而不是居中弹窗：表单要在键盘上方，底部对齐时键盘一起、内容就顶着走；
 * 居中弹窗在矮屏上会被键盘压成一条缝。这也和原生那套 AlertDialog 的观感区分开——
 * 它承载的是"临时看一眼"，这里是"要打字"。
 *
 * 返回键交给 backstack：谁弹出谁注册，最上面那层先关。
 */
defineProps({
  title: { type: String, default: '' },
  subtitle: { type: String, default: '' },
  /** 纯信息面板：不要顶部短杠与右上角的叉，只靠点遮罩/返回键关闭。 */
  bare: { type: Boolean, default: false },
  sheetClass: { type: String, default: '' },
})

const emit = defineEmits(['close'])

const close = () => emit('close')

onMounted(() => pushBack(close))
onBeforeUnmount(() => popBack(close))
</script>

<template>
  <!--
    传送到 body：页面切换时 .rise 动画与 .content 的滚动容器都会给 fixed 元素造出
    "新的包含块"，弹层于是被钉在卡片上、还被滚动区裁掉半边。挂到 body 上就没有这些祖先。
  -->
  <Teleport to="body">
    <div class="sheet-mask" @click.self="close">
      <div class="sheet raised" :class="sheetClass" role="dialog" aria-modal="true">
        <div v-if="!bare" class="sheet-grip" />
        <header class="sheet-head">
          <div class="grow">
            <h2 class="h2">{{ title }}</h2>
            <p v-if="subtitle" class="cap-3" style="margin: 4px 0 0">{{ subtitle }}</p>
          </div>
          <button v-if="!bare" v-ripple type="button" class="icon-btn raised-sm press" @click="close">
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round">
              <path d="M6 6l12 12M18 6 6 18" />
            </svg>
          </button>
        </header>

        <div class="sheet-body">
          <slot />
        </div>

        <footer class="sheet-foot">
          <slot name="foot" />
        </footer>
      </div>
    </div>
  </Teleport>
</template>
