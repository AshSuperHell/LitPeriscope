import { createApp } from 'vue'
import App from './App.vue'
import './styles/neo.css'
import './styles/m3e.css'
import { vFit } from './lib/fit'
import { vRipple } from './lib/ripple'
import { bindViewportHeight } from './lib/viewport'

// 先钉住整屏高度再挂载：WebView 的百分比高度不可靠，晚一步就会先闪一下白屏
bindViewportHeight()

createApp(App)
  // v-fit：单行数字/标题按容器宽度缩号，竖屏上不靠砍字也不溢出（见 lib/fit.js）
  .directive('fit', vFit)
  // v-ripple：Material 3 Expressive 水波纹反馈（Neo 下自动静默）
  .directive('ripple', vRipple)
  .mount('#app')
