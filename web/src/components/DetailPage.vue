<script setup>
import { onMounted, onUnmounted } from 'vue'
import { popBack, pushBack } from '../lib/backstack'
import { useHeadCollapse } from '../lib/head'

/**
 * 设置二级页的骨架：大标题 + 可滚内容。
 *
 * 和原生 DetailScaffold 同构；返回走 Web 的返回栈（见 lib/backstack），
 * 系统返回键就够用了，标题栏左上角不再放返回按钮 —— 顶格一行大字更干净。
 * 返回栈挂在这里而不是每个页面各写一遍，是因为漏一个就会表现出"按返回直接退到桌面"。
 */
defineProps({
  title: { type: String, required: true },
})
const emit = defineEmits(['close'])

/** 二级页的大标题同样吸顶，滚下去缩成一档小标题，别把标题划走。 */
const hdr = useHeadCollapse()

const close = () => emit('close')

/*
 * 二级页和一级页共用一个滚动容器（.content 在 App 里，不随组件销毁）。
 * 不搬一下滚动位置，从列表底部点进来会落在"页面中间"，看着像丢了一截标题。
 *
 * 只做"进来归零"，不做"退回去还原"：还原要跨过一次路由切换/组件销毁，
 * 拿旧的高度去设新容器，反而会把下一页顶到半截——收益不值这个风险。
 */
const scroller = () => document.querySelector('.content')

onMounted(() => {
  const el = scroller()
  if (el) el.scrollTop = 0
  pushBack(close)
})
onUnmounted(() => popBack(close))
</script>

<template>
  <div class="wrap stack">
    <header class="topbar detail-head page-head" :style="{ '--hdr': hdr }">
      <h1 class="h1 grow" style="margin: 0">{{ title }}</h1>
    </header>
    <slot />
  </div>
</template>
