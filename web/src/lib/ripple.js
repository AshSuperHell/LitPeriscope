/**
 * Material 3 Ripple 水波纹 Vue 指令。
 *
 * 只在 `data-ui="m3e"` 时激活；经典新拟态（Neo）下保持零开销与原生按压缩放。
 * 确保目标元素拥有相对定位与 overflow: hidden（由 CSS 配合兜底），从 pointerdown
 * 坐标扩散半透明圆形涟漪。
 */
function spawnRipple(el, event) {
  if (document.documentElement.dataset.ui !== 'm3e') return
  if (el.disabled || el.getAttribute('aria-disabled') === 'true') return

  const rect = el.getBoundingClientRect()
  if (!rect.width || !rect.height) return

  const cx = event.clientX ? event.clientX - rect.left : rect.width / 2
  const cy = event.clientY ? event.clientY - rect.top : rect.height / 2
  const dx = Math.max(cx, rect.width - cx)
  const dy = Math.max(cy, rect.height - cy)
  const radius = Math.sqrt(dx * dx + dy * dy)
  const size = Math.ceil(radius * 2)

  // 保证容器能裁切水波纹
  const cs = getComputedStyle(el)
  if (cs.position === 'static') el.style.position = 'relative'
  if (cs.overflow !== 'hidden') el.style.overflow = 'hidden'

  const wave = document.createElement('span')
  wave.className = 'm3-ripple'
  wave.style.width = `${size}px`
  wave.style.height = `${size}px`
  wave.style.left = `${cx - size / 2}px`
  wave.style.top = `${cy - size / 2}px`
  el.appendChild(wave)

  let released = false
  let done = false
  const cleanup = () => {
    if (done) return
    done = true
    wave.remove()
    window.removeEventListener('pointerup', onUp)
    window.removeEventListener('pointercancel', onUp)
  }
  const fadeOut = () => {
    if (done || released) return
    released = true
    wave.classList.add('out')
    window.setTimeout(cleanup, 280)
  }
  const onUp = () => fadeOut()

  window.addEventListener('pointerup', onUp, { once: true })
  window.addEventListener('pointercancel', onUp, { once: true })
  // 兜底自动淡出，防止某些触摸中断没发 pointerup
  window.setTimeout(fadeOut, 320)
}

export const vRipple = {
  mounted(el, binding) {
    if (binding.value === false) return
    const handler = (e) => {
      if (e.button !== undefined && e.button !== 0) return
      spawnRipple(el, e)
    }
    el.__m3Ripple = handler
    el.addEventListener('pointerdown', handler, { passive: true })
  },
  updated(el, binding) {
    if (binding.value === false && el.__m3Ripple) {
      el.removeEventListener('pointerdown', el.__m3Ripple)
      delete el.__m3Ripple
    } else if (binding.value !== false && !el.__m3Ripple) {
      const handler = (e) => {
        if (e.button !== undefined && e.button !== 0) return
        spawnRipple(el, e)
      }
      el.__m3Ripple = handler
      el.addEventListener('pointerdown', handler, { passive: true })
    }
  },
  unmounted(el) {
    if (el.__m3Ripple) {
      el.removeEventListener('pointerdown', el.__m3Ripple)
      delete el.__m3Ripple
    }
  },
}
