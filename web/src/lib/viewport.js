/**
 * 把整屏高度钉成具体像素。
 *
 * ## 为什么不能用 CSS 自己算
 *
 * 真机（Android WebView，Chromium 155）上量到的三组数：
 *
 *   innerHeight          805   ✅
 *   html.clientHeight    806   ✅
 *   html 的 height:100%  0px   ❌
 *   100dvh               0     ❌
 *
 * 百分比高度在第一环就断了 —— HTML 元素拿不到初始包含块的高度，解析成 0；
 * 于是 body / #app / .app 跟着全是 0，`.content` 的 clientHeight 等于 scrollHeight，
 * 内容被 overflow 裁光，屏幕上只剩 position:fixed 的底栏。这就是"白屏但有底栏"。
 *
 * 试过绕路：把 .app 改成 position:fixed + inset:0 —— 高度是回来了，但它的
 * 包含块对齐的是屏幕原点而不是 WebView 的内容区，页头第一行正好钻到状态栏底下。
 *
 * 所以正面修：启动时用 innerHeight 把 html 的高度写成像素（--app-h），
 * 后面的 height:100% 链条全部恢复正常。旋转、分屏、键盘弹出都会改 innerHeight，
 * 跟着一起更新。
 */

function apply() {
  const h = Math.round(window.innerHeight || 0)
  // innerHeight 为 0 的瞬间（页面还在初始化）不要写，免得把高度钉死成 0
  if (h > 0) document.documentElement.style.setProperty('--app-h', `${h}px`)
}

export function bindViewportHeight() {
  apply()
  window.addEventListener('resize', apply, { passive: true })
  // 旋转时 innerHeight 往往滞后一两帧才更新，补一次
  window.addEventListener('orientationchange', () => setTimeout(apply, 120), { passive: true })
  window.visualViewport?.addEventListener('resize', apply, { passive: true })
}
