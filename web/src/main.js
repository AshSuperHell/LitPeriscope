import { createApp } from 'vue'
import App from './App.vue'
import './styles/neo.css'
import { vFit } from './lib/fit'
import { bindViewportHeight } from './lib/viewport'

// 先钉住整屏高度再挂载：WebView 的百分比高度不可靠，晚一步就会先闪一下白屏
bindViewportHeight()

createApp(App)
  // v-fit：单行数字/标题按容器宽度缩号，竖屏上不靠砍字也不溢出（见 lib/fit.js）
  .directive('fit', vFit)
  .mount('#app')
