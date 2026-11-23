/**
 * 单行文字「缩号到刚好放得下」。
 *
 * ## 为什么不能只靠 CSS
 *
 * 没有任何一条属性做得到"字号跟着容器宽度自动收"。`clamp()` 之类只能跟视口，
 * 跟不了"这一格有多宽、这几个字符有多长"；`text-overflow: ellipsis` 是直接砍字，
 * 数字被砍掉一位比换行还糟（`108.5` 变成 `108…`）。所以只能量：拿文字的宽度
 * 比容器的宽度，按比例把字号收下来。
 *
 * ## 为什么不改字号再量
 *
 * 最直觉的写法是「把 font-size 设回基准 → 读 scrollWidth → 超了就减一档 → 再读」。
 * 那是逐帧改布局，配 ResizeObserver 会自己喂自己：字号变 → 高度变 → 观察器回调 →
 * 字号设回基准 → … 一帧一帧地抖。
 *
 * 这里的做法是量一份**离屏的尺子**：把同样的字体、字号、字距抄到一只不可见的
 * span 上，量它有多宽。被量的元素一次都不动布局，算完只写一次 font-size，
 * 所以观察器再怎么回调也是幂等的。
 */

const RULER = document.createElement('span')
RULER.setAttribute('aria-hidden', 'true')
RULER.style.cssText =
  'position:fixed;left:-9999px;top:0;visibility:hidden;pointer-events:none;white-space:nowrap;padding:0;border:0'

let rulerReady = false
function ruler() {
  if (!rulerReady && document.body) {
    document.body.appendChild(RULER)
    rulerReady = true
  }
  return RULER
}

/** 抄一份排版参数到尺子上，返回这段文字的像素宽度。 */
function measure(el, size, text) {
  const cs = getComputedStyle(el)
  const r = ruler()
  if (!r) return 0
  r.style.fontFamily = cs.fontFamily
  r.style.fontWeight = cs.fontWeight
  r.style.fontStyle = cs.fontStyle
  r.style.fontVariantNumeric = cs.fontVariantNumeric
  r.style.letterSpacing = cs.letterSpacing
  r.style.fontSize = `${size}px`
  r.textContent = text
  return r.getBoundingClientRect().width
}

/** 元素没被我们改过字号时的字号：读一次再还回去，同帧内完成，不产生可见跳动。 */
function baseSize(el) {
  const prev = el.style.fontSize
  el.style.fontSize = ''
  const size = parseFloat(getComputedStyle(el).fontSize) || 16
  el.style.fontSize = prev
  return size
}

/**
 * 把 el 的字号收到内容刚好放得下。
 *
 * 缩放比例下限来自 `data-fit-min`（默认 0.62）：再小就不像"缩号"而像"错版"，
 * 剩下的交给外层已有的 ellipsis 兜。
 */
export function fitText(el) {
  if (!el || !el.isConnected) return
  const box = el.clientWidth
  if (box <= 0) return

  const text = el.textContent || ''
  if (!text.trim()) return

  const base = baseSize(el)
  const min = Math.max(0.3, Math.min(1, Number(el.dataset.fitMin) || 0.62))
  const natural = measure(el, base, text)
  // 量不到（还没挂上 DOM / 字体没就绪）就不动它，别把字号写成 0
  if (!natural) return

  // 留 1px：尺子是亚像素四舍五入过的，卡在边界上会差一丝
  const factor = natural <= box - 1 ? 1 : Math.max(min, (box - 1) / natural)
  const next = (base * factor).toFixed(2)

  // 幂等：ResizeObserver 因为这次改动回调进来时，算出来还是同一个人数，直接跳过
  if (el.dataset.fitSize === next) return
  el.dataset.fitSize = next
  el.style.fontSize = `${next}px`
}

const observers = new WeakMap()
const queue = new Set()
let raf = 0

function flush() {
  raf = 0
  const list = [...queue]
  queue.clear()
  list.forEach(fitText)
}

function schedule(el) {
  queue.add(el)
  if (!raf) raf = requestAnimationFrame(flush)
}

/**
 * `v-fit`：给需要"永远撑不满也不溢出"的单行文字用。
 *
 * 用法上有两个前提，缺一个量出来就是错的：
 * 1. 元素自己是**定宽**的（block 且 width:100%，或 flex 里 max-width:100%）——
 *    宽度跟着内容走的元素，clientWidth 永远等于文字宽度，自然永远"放得下"；
 * 2. 文字单行（`white-space: nowrap`），否则宽度会在换行处断开，量不到真实长度。
 */
export const vFit = {
  mounted(el) {
    schedule(el)
    const ro = new ResizeObserver((entries) => {
      // 只有"容器给出的大小"变了才重算；自己字号变了导致的高度变化不再触发下一轮
      if (entries.some((e) => e.target === el)) schedule(el)
    })
    ro.observe(el)
    if (el.parentElement) ro.observe(el.parentElement)
    observers.set(el, ro)
  },
  updated(el) {
    // 文案换了（余额、学分）要重算：尺子量的是当前这段字
    schedule(el)
  },
  unmounted(el) {
    observers.get(el)?.disconnect()
    observers.delete(el)
    queue.delete(el)
  },
}
