import { onBeforeUnmount, onMounted, ref } from 'vue'

/**
 * 输入法是否在前台。
 *
 * 两个信号，原生优先：
 *  1. WebShell 用 WindowInsets 的 IME 可见性直接调 `window.__neoKeyboard(bool)`；
 *     这个最准，也能区分「按返回收起键盘、但焦点还留在输入框」和「真的在打字」。
 *  2. 浏览器预览没有原生信号，退回看焦点是否落在可编辑元素上。
 *
 * 之前只靠 `innerHeight` 变矮来猜。edge-to-edge 下 WebView 由外层 padding 让位，
 * 这个信号不一定按时到，dock 就留在原地被键盘顶起来 —— 不再猜高度了。
 */
export function useKeyboard() {
  const open = ref(false)
  let nativeSeen = false

  function editable() {
    const el = document.activeElement
    return (
      !!el &&
      (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA' || el.isContentEditable === true)
    )
  }

  /** 原生推来的 IME 可见性。键盘一收起就照实恢复，哪怕焦点还在输入框里。 */
  function native(visible) {
    nativeSeen = true
    open.value = !!visible
  }

  function syncFocus() {
    // 一聚焦就先收 dock：键盘动画开始之前它就没了，不会被顶起来
    if (editable()) {
      open.value = true
      return
    }
    // 有原生信号时等它说收起；没有原生时（浏览器）直接按焦点恢复
    if (!nativeSeen) open.value = false
  }

  const onIn = () => syncFocus()
  const onOut = () => setTimeout(syncFocus, 60)

  onMounted(() => {
    window.__neoKeyboard = native
    syncFocus()
    document.addEventListener('focusin', onIn, true)
    document.addEventListener('focusout', onOut, true)
  })

  onBeforeUnmount(() => {
    if (window.__neoKeyboard === native) delete window.__neoKeyboard
    document.removeEventListener('focusin', onIn, true)
    document.removeEventListener('focusout', onOut, true)
  })

  return open
}
