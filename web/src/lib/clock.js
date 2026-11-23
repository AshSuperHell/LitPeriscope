import { onBeforeUnmount, onMounted, ref } from 'vue'
import { nowMinutes } from './format'

/**
 * 一个会走的"现在"。
 *
 * ## 为什么值得单独抽出来
 *
 * 之前 `const now = nowMinutes()` 是**挂载那一刻**的快照：页面一进来就把时间冻住了。
 * 于是时钟（每秒自己走）和状态（判断"在上课/已上完"用的那个 now）会给出两个答案 ——
 * 09:40 页头写着 09:40，卡片上却还是「还剩 46 分」。切走再切回来才"恢复"，
 * 因为那等于重新挂载。凡是拿时间做判断的地方都必须用同一个会走的源。
 *
 * ## 为什么两个粒度
 *
 * - `time`：`Date` 对象，跟着 [every] 毫秒刷。表盘秒针、课表"当前第几节"要它；
 * - `now`：只有分钟数，**值不变不写**。判断上课/下课、剩余分钟都到分钟级就够，
 *   一分钟一刷等于让后半页的 computed 一秒钟重算一次，没必要。
 *
 * 回前台时要立刻同步一次：锁屏两小时再解锁，等下一次 tick 才更新，那两小时就是错的。
 */
export function useClock({ every = 15000 } = {}) {
  const time = ref(new Date())
  const now = ref(nowMinutes())
  let timer = 0

  function sync() {
    const d = new Date()
    time.value = d
    const m = d.getHours() * 60 + d.getMinutes()
    if (m !== now.value) now.value = m
  }

  function onVisible() {
    if (!document.hidden) sync()
  }

  onMounted(() => {
    sync()
    timer = window.setInterval(sync, every)
    document.addEventListener('visibilitychange', onVisible)
  })

  onBeforeUnmount(() => {
    window.clearInterval(timer)
    document.removeEventListener('visibilitychange', onVisible)
  })

  return { time, now, sync }
}
