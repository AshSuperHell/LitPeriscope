/**
 * Web 侧的一层"返回栈"。
 *
 * 原生返回键只会调一个 `window.__neoBack`，但"退一层"的含义有好几种：关掉帮助页、
 * 收起考试表单、从二级页回概览。让 App.vue 记住所有这些状态，等于把每个子组件的
 * 开合都往父级抬一遍——表单状态会因此被拆成两处。
 *
 * 所以反过来：谁打开了一层，谁把自己的关闭函数压进来；返回键永远问最上面那个。
 * 数组而不是单个回调，是因为帮助页可能盖在考试表单上（从考试页点"怎么记考试"）。
 */
const stack = []

export function pushBack(fn) {
  if (typeof fn === 'function' && !stack.includes(fn)) stack.push(fn)
}

export function popBack(fn) {
  const i = stack.lastIndexOf(fn)
  if (i >= 0) stack.splice(i, 1)
}

/** 消费一次返回；栈空返回 false，交给上层（切回概览 / 退出 App）。 */
export function runBack() {
  const fn = stack[stack.length - 1]
  if (!fn) return false
  stack.pop()
  fn()
  return true
}
