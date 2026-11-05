# Luo-lit · 洛lit

洛阳理工学院教务（课表 / 成绩）客户端。**Kotlin + Jetpack Compose** 原生重写，取代原来的 WebView 套壳版。

| | 旧版 `lit_-periscope` | 新版 `app-android` |
|---|---|---|
| 语言 | Java 17 | Kotlin 2.1 |
| 界面 | WebView 加载本地 `index.html` + `app.js`（约 1100 行 JS） | Jetpack Compose（Material 3） |
| 页面状态 | JS 里一个全局 `S` 对象 | 单一 `StateFlow<UiState>` |
| 前后端通信 | `@JavascriptInterface` + Promise 桥 + JSON 字符串往返 | 直接调用 Kotlin 函数 |
| 应用名 | lit-kb | 洛lit / Luo-lit |
| 包名 | `cn.lit.kb` | `com.luolit.app` |
| 体积 | 52 KB APK | 11 MB release |

APK：`app/build/outputs/apk/release/app-release.apk`

---

## 一、旧版是怎么跑的

```
MainActivity.java            WebView 宿主
  ├─ file:///android_asset/index.html
  │     ├─ app.js   ← 1100 行：渲染 4 个页面、算时间、拼 HTML 字符串
  │     └─ native.js ← 33 行 Promise 桥
  ├─ Bridge.request(method, path, id)  ← JS 调 Java
  │     └─ route() 分发 /api/state、/api/refresh、/api/login…
  ├─ DataService.java  ← 教务数据整理（457 行）
  └─ LitApi.java       ← HttpURLConnection 直连 lljw.lit.edu.cn

LoginActivity.java   WebView 打开教务登录页，捞出 JSESSIONID
Store.java           SharedPreferences 存 Cookie / 用户 / 数据快照
LoginState.java      静态 volatile 变量，供 JS 轮询 /api/login/status
```

**关键观察：网页层根本没有真正的网络请求。** `app.js` 里唯一的 `fetch` 是桌面浏览器场景的兜底，
在 App 里所有 `/api/*` 都由 `native.js` 转成 `AndroidLit.request()`，走 Java 直接在同一个进程里处理。
也就是说——**WebView 在这里纯粹是个渲染器**，它承担的全部工作就是「把 JSON 拼成 HTML 字符串」。
这是这次重构判断的核心依据。

---

## 二、旧版的问题（按影响排序）

| # | 问题 | 具体表现 | 新版怎么解决 |
|---|---|---|---|
| 1 | 渲染层太重 | 每次刷新、翻周、切页都要重新拼几千字符的 HTML 再 `innerHTML` 赋值，首屏白屏、翻周掉帧 | Compose 只重组变化的部分；`LazyColumn` 按需组合 |
| 2 | 状态分散在两处 | `S` 在 JS 里，`LoginState` 是 Java 静态变量，靠 `setInterval` 每 1.2 秒轮询 `/api/login/status` | 登录页直接 `setResult` 回传 Cookie，没有轮询 |
| 3 | 主题要手动对齐 | JS 改完网页配色，还要通过 `AndroidLit.setTheme(dark)` 反过来通知 Java 改状态栏；`themeFromJs` 标志位防打架 | 一个 `theme` 字符串驱动 `LitKbTheme`，系统栏跟着走 |
| 4 | 响应式靠 CSS 断点 | `< 620dp` 显示按天列表、`≥ 620dp` 显示 7 列网格，两套 DOM 同时存在靠 CSS 隐藏 | `wide = widthDp >= 620` 只组合其中一套，另一套不创建 |
| 5 | 字符串拼 HTML 无类型 | `esc()` 做转义，字段名全是字符串，改错一个字要跑起来才知道 | `@Serializable` 数据类，编译期检查 |
| 6 | 大对象存在 SharedPreferences | 整份课表 JSON（几十 KB）塞进 `SharedPreferences`，每次读取都在主线程解析 | 快照存独立文件 + `kotlinx.serialization`，后台线程读写 |
| 7 | 生命周期隐患 | `MainActivity` 用 `onBackPressed()` 覆盖，`web.destroy()` 时机随意 | `OnBackPressedCallback` + ViewModel 持有状态，旋转不重建 |

---

## 三、技术栈对比与结论

评估过三条路：

### 方案 A：Flutter

| | |
|---|---|
| 优势 | 一套 Dart 代码同时出 Android/iOS；`CustomPaint` 画课表网格很顺手；热重载体验好 |
| 劣势 | 要引入 Dart 工具链和约 1 GB 的 Flutter SDK；**验证码登录页仍然得嵌 `webview_flutter`**，等于在最稳定的入口上又套一层；与现有 Java 代码零复用，`LitApi`/`DataService` 的 650 行逻辑要整体重写；产物体积比原生大 5～8 MB |
| 适用前提 | 需要 iOS 版本 |

### 方案 B：Kotlin + 传统 View（XML + ViewBinding）

| | |
|---|---|
| 优势 | 最稳，工具链最成熟，与现有 Java 代码可 1:1 迁移 |
| 劣势 | 课表那种「7×4 动态网格 + 每格不定数量卡片」要么手写 `RecyclerView` 多类型 Adapter，要么自定义 `ViewGroup`；深色主题要维护两套 `values`；代码量比 Compose 多约 40% |

### 方案 C：Kotlin + Jetpack Compose ✅ 选中

| | |
|---|---|
| 优势 | `LitApi` / `DataService` 的算法逻辑可以从 Java 近乎逐行翻译过来，教务接口那些坑（周次回推、学期区间探测）不用重新踩；单一 `StateFlow` 天然解决状态分散；Material 3 自带深色主题；课表网格用 `Row/Column + weight` 十几行就能写 |
| 劣势 | 需要 Kotlin 2.x + AGP 8.x；release 包 11 MB（可接受） |

**结论：方案 C。** 决定性理由是**不需要跨平台**——这个 App 只服务洛阳理工的学生，iOS 版本没有诉求；
而唯一的跨平台诉求（登录页）恰恰是 WebView，用 Flutter 反而更绕。
同时旧版的核心价值在那 650 行教务接口逻辑，Kotlin 能直接继承，Flutter 要整体重写。

**什么情况下该换 Flutter**：如果要同时上 iOS，且愿意重写教务逻辑、接受登录页继续用 WebView。

---

## 四、新版的架构

```
app/src/main/java/com/luolit/app/
├── MainActivity.kt            入口，enableEdgeToEdge + setContent
├── data/
│   ├── Model.kt               @Serializable 数据模型（Lesson/Week/Grades/Snapshot…）
│   ├── LitApi.kt              教务只读接口（HttpURLConnection + kotlinx.serialization）
│   ├── DataService.kt         周次/学期/课表/成绩整理（对应旧版 DataService.java）
│   ├── Store.kt               Cookie / 主题 / 快照存储
│   └── SyncPayload.kt         账号同步码的编解码、时效与校验和
├── login/
│   └── LoginActivity.kt       原生 WebView 登录页，捞 JSESSIONID
├── scan/
│   └── Scan.kt                ZXing 扫码参数
└── ui/
    ├── TaskViewModel.kt       单一状态源 UiState + Phase 状态机
    ├── LitKbApp.kt            外壳 / 侧栏 / 底部标签栏 / 页面骨架
    ├── Theme.kt               Dracula + Everforest 配色、字号档位
    ├── Widgets.kt             卡片、课程块、实时状态条等
    ├── Common.kt              日期/时间/数字格式化
    ├── SyncUi.kt              同步二维码弹窗、扫码登录卡片
    ├── OverviewScreen.kt      概览
    ├── WeekScreen.kt          课表（手机按天时间轴 / 平板 7 列时间网格）
    ├── GradesScreen.kt        成绩
    └── SettingsScreen.kt      设置
```

**状态机**：`Boot → NeedLogin / Loading → Ready / Failed`。
UI 只读 `UiState`，所有动作都是 `vm.xxx()`，没有回传 JSON、没有字符串解析。

**保留的原生 WebView 只有一处**：登录页。教务站的登录表单带验证码，且返回 HttpOnly Cookie，
用系统 WebView 取 `CookieManager.getCookie()` 是唯一稳妥的方式——这一点新旧版一致。

---

## 五、功能对照

| 功能 | 旧版 | 新版 |
|---|---|---|
| 概览 | 问候语、实时状态条、学期进度、今天的课、这一周柱状图、接下来 3 节、GPA 速览 | 全部保留；「这一周」改为按天分格，显示当天每节课的色条 |
| 课表 | 4 大节 × 7 天，手机按天列表 / 平板网格，翻周 | 全部保留，网格用 Compose 重写；上午/下午分隔线、卡片紧凑化 |
| 成绩 | GPA / 均分 / 学分 / 门数，按学期分组，搜索 | 全部保留 |
| 设置 | 登录状态、刷新、主题、关于 | 全部保留，去掉无意义的「退出应用」（那是桌面版的遗留） |
| 登录 | WebView 取 Cookie | 同，但改为 `setResult` 直接回传 |
| 主题 | 跟随系统 / 浅色 / 深色 | **Dracula**（深色）/ **Everforest**（浅色）/ 跟随系统 |
| 字号 | 固定 | 标准 / 大 / 特大 三档，默认大 |
| 导航 | 顶部标签 | 竖屏底部标签栏，横屏左侧导航栏 |
| 账号同步 | 无 | 生成二维码，另一台设备扫码即可登录（不顶号） |
| 自动刷新 | 回到前台且数据超 5 分钟 | 同（`Store.dataAt` 判断） |

---

## 六、构建

签名信息放在 `keystore.properties`（不进版本库，参考 `keystore.properties.example`）。
没有这个文件时 release 会打成未签名包，仍可构建。

```powershell
cd app-android
./gradlew :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

需要已安装 JDK 17 与 Android SDK（platform 36）。SDK 路径写在 `local.properties`：

```properties
sdk.dir=/path/to/Android/Sdk
```

---

## 账号同步

设置 → 账号同步，或在未登录页直接点「扫码登录」。

- **生成端**：把当前 `JSESSIONID` 打包成二维码，有效期 2 分钟，带倒计时与短校验和。
- **接收端**：用 ZXing 扫码导入，直接沿用同一条会话。

这样做的目的是**不顶号**：教务系统同一账号重新登录会让前一台掉线，而同步是同一条会话的复制，
两端同时在线。代价是二维码本身就是凭据，所以加了时效、校验和与明确的使用提示。

已知取舍：二维码没有加密（接收端没有共享密钥），只适合自己设备之间用。

## 七、已知限制

- 登录仍需人工输验证码，无法自动化。
- 只读教务接口，不改动任何教务数据。
- 网络仅访问 `lljw.lit.edu.cn`。
- 最低 Android 8.0（minSdk 26），已在小米 25053RP5CC（Android 17 / SDK 37，854×1280dp 平板）真机验证。
- 未做混淆（`isMinifyEnabled = false`），release 包 11 MB；开启 R8 后可压到约 4 MB。
