# 洛理 Lite（NextVision）Material Design 3 Expressive UI 重构、竖屏周课表与桌面小组件优化方案

> 本文档面向当前 `NextVision`（v2.0.0 混合架构：Kotlin 能力层 + `WebShell` 托管 Vue 3/Vite 表现层 + 原生 `RemoteViews` 桌面小组件），针对三项核心升级需求给出可落地的设计规范、架构选型、交互细节与实施路线图。

---

## 目录

1. [总体架构与设计方向](#一总体架构与设计方向)
2. [模块一：高浓度 Google Material Design 3 Expressive UI 体系（对标 SukiSU-Nova）](#二模块一高浓度-google-material-design-3-expressive-ui-体系对标-sukisu-nova)
3. [模块二：课表页竖屏整周课表 + 左右滑动日期条自动刷新周次](#三模块二课表页竖屏整周课表--左右滑动日期条自动刷新周次)
4. [模块三：桌面课表小组件 UI 焕新与体验优化](#四模块三桌面课表小组件-ui-焕新与体验优化)
5. [分阶段实施路线与文件改动清单](#五分阶段实施路线与文件改动清单)
6. [需要确认的决策点](#六需要确认的决策点)

---

## 一、总体架构与设计方向

### 1.1 现状盘点

- **主界面架构**：`MainActivity.kt` 开启 `USE_WEB_UI = true`，通过 `WebShell.kt` 托管 Vue 3 + Vite 单页应用（`web/src/`）。当前样式全部写在 `web/src/styles/neo.css`（3265 行），视觉为**新拟态（Neumorphism）+ 液态玻璃折射底栏**（`Dock.vue`），整体层级靠双侧凹凸投影表达，与 Google Material Design 3 设计语言截然相反。
- **课表页局限**：`web/src/screens/Schedule.vue` 仅在 `window.innerWidth > window.innerHeight`（横屏）时渲染整周七列网格，竖屏被锁死在单日时间轴；上方 `.day-strip` 仅展示单周 7 天静态格，无法左右滑动翻周；且 `WebState.kt` 每次只推送单周 `weekDays`（翻周还会连带污染概览页）。
- **桌面小组件局限**：`app/src/main/java/com/luolit/app/widget/` 采用原生 `RemoteViews` + `RemoteViewsService`，已针对 HyperOS / 小米桌面做好 `400ms` 延后补推与 `wrap_content` 热区适配；但视觉仍停留在早期静态风格（衬线体 `serif` + 硬编码薄荷绿 `#3D9A6C` + 缺失深色适配 + 窄卡/宽卡共用一套三行堆叠项 + 无课程色区分与进行中/已结束状态）。

### 1.2 拆解 `SukiSU-Nova/SukiSU-Nova` 的“高浓度 M3 Expressive 味道”

分析 `SukiSU-Nova` 仓库源码（`ui/theme/MaterialTheme.kt`、`ui/component/material/SegmentedList.kt`、`TonalCard.kt`、`ExpressiveSwitch.kt`、`ui/webui/MonetColorsProvider.kt`、`ui/UiMode.kt`），其极其浓厚的 Google Material Design 3 质感来自以下 **6 大核心要素**：

1. **真·动态取色（Material You / Monet）与完整色阶角色**：彻底告别阴影拟态，全面采用 `surfaceContainer` 五级色阶 + `primaryContainer` / `secondaryContainer` / `tertiaryContainer` 大面积撞色容器；支持 Android 12+ 壁纸动态取色、自定义种子色、纯黑 AMOLED 深色模式。
2. **M3 Expressive 分段组合列表（`SegmentedList`）**：同类列表项不再用细横线分隔，而是拆为独立圆角块——**首项外圆角 `24dp`、末项外圆角 `24dp`、相邻内圆角 `6dp`、项间距 `2dp–3dp`（露出底色 `surfaceContainer`）**，配合 `primary` 强调色的分组标题（`TitleSmallEmphasized`）。这是目前最具辨识度的 Google M3 Expressive 招牌语言。
3. **纯色阶吨位卡片（`TonalCard`）+ 弹簧按压反馈**：零浮雕投影，靠 `surfaceContainerLowest` / `surfaceBright` 与底层 `surfaceContainer` 形成通透对比；点击时触发 `scale(0.97)` 弹簧回弹（`Spring.DampingRatioMediumBouncy`）+ 标准 MD3 Ripple 水波纹 + 轻触觉反馈。
4. **Expressive 控件家族**：带 `✓ / ×` 图标的粗轨 Switch（`ExpressiveSwitch`）、带药丸 Active Indicator 的 Navigation Bar、带勾选态的 FilterChip / Connected Segmented Button、圆角矩形 FAB、28dp 大圆角 BottomSheet。
5. **WebView 原生 Monet CSS 变量实时注入（`MonetColorsProvider`）**：Kotlin 侧将 `ColorScheme` 的全部 30+ 颜色角色实时序列化为 `:root { --primary: ...; --surfaceContainer: ...; }` 注入 WebView，使 Web 页面拥有与原生 Pixel / Compose 完全一致的动态色彩体系。
6. **双 UI 模式并存架构（`UiMode.Material` / `UiMode.Miuix`）**：将 M3 Expressive 设为默认主界面，同时允许喜欢旧版风格的用户在设置里随时切回（对应洛理 Lite：`Material 3 Expressive（默认）` / `新拟态 Neo`）。

### 1.3 技术路线对比与推荐

| 维度 | 路线 A：WebShell + M3 Expressive 独立设计系统 + Kotlin 原生 Monet 注入（**推荐**） | 路线 B：切回 `USE_WEB_UI = false`，纯 Jetpack Compose Material3 Expressive 重写 |
| :--- | :--- | :--- |
| **与当前 NextVision 架构契合度** | 极高：复用 v2.0 全部新增页面（寝室电费、状态栏三灯、表盘、二级设置页、WebBridge） | 较低：旧 Compose 代码已落后于 v2.0（缺少电费、新概览、新设置结构等），需大规模补齐 |
| **MD3 还原度（“味道浓度”）** | **95%+**：Kotlin 原生取 Android 12+ 系统 Monet 色板注入 CSS 变量 + 完整 M3E 分段列表/药丸底栏/涟漪/弹簧动效 | **100%**：直接用 `androidx.compose.material3` 1.4/1.5-alpha 原生 Expressive API |
| **双 UI 切换能力** | 天然支持：切换 `<html data-ui="m3e | neo">` 即可在 M3E 与旧拟态之间秒切（对标 SukiSU-Nova 双 UI） | 维护两套完全不同的技术栈 UI，同步成本高 |
| **研发周期与风险** | **短、风险低**，可在浏览器 `vite dev` 实时热重载精调每像素，再打包真机验收 | **长（3–4 倍工作量）**，且依赖升级（AGP/Kotlin/Compose Material3 alpha）易引连锁问题 |

> **推荐采用路线 A**（并在架构设计上把全部颜色角色严格对齐 Material 3 规范，同时保留路线 B 升级空间）。若你明确更倾向路线 B 全原生 Compose，可在实施前直接指定。

---

## 二、模块一：高浓度 Google Material Design 3 Expressive UI 体系（对标 SukiSU-Nova）

### 2.1 色彩引擎：Kotlin 原生 Monet 提取 + CSS Token 桥接

借鉴 SukiSU-Nova 的 `MonetColorsProvider.kt` 思路，在 Android 侧新增 `MonetPalette.kt`：

1. **取色来源（优先级）**：
   - **动态取色（默认开启，Android 12 / API 31+）**：直接调用 `dynamicLightColorScheme(context)` / `dynamicDarkColorScheme(context)` 获取系统壁纸生成的完整 30+ 项 MD3 `ColorScheme`。
   - **内置精选种子色（Android 8–11 兜底，或用户关闭动态取色后自选）**：
     - `Google Blue`（`#1A73E8`，经典 Pixel 蓝）
     - `洛理青绿`（`#006B5B`，校园识别色）
     - `Expressive 紫罗兰`（`#6750A4`，MD3 经典紫）
     - `暖珊瑚`（`#B3261E` / `#C4512D`，活力橙红）
     - `琥珀金`（`#8C5000`，温和米金）
   - **纯黑 AMOLED 模式（深色可选）**：开启后将 `background` / `surface` 压至 `#000000`，`surfaceContainerLow` 设为 `#0D0E11`，`surfaceContainer` 设为 `#141519`（与 SukiSU-Nova `isAmoled` 逻辑一致）。
2. **颜色注入链路**：
   - `WebState.kt` 快照新增 `uiStyle`（`M3E` / `Neo`）、`dynamicColor`、`seedColor`、`amoled`、`palette`（完整 M3 Token Map）；
   - `WebShell.kt` 外层安全区底色（`drawBehind`）同步切换为当前 `surfaceContainer`（M3E 模式不再画拟态的椭圆径向渐变，确保与 WebView 零接缝）；
   - `App.vue` 收到 `palette` 后批量写入 `document.documentElement.style.setProperty('--md-sys-color-*', hex)`，同时给 `<html>` 挂上 `data-ui="m3e"`（或 `neo`）。

#### 核心 M3E Token 映射规范（浅色默认 Google Blue 示例）

| M3 Token | 浅色值 | 深色值 | AMOLED 深色 | 用途 |
| :--- | :--- | :--- | :--- | :--- |
| `--md-bg` (`surfaceContainer`) | `#EFF2F8` | `#1C1F26` | `#000000` | 页面底层画布（衬托高对比白卡片） |
| `--md-surface` (`surfaceContainerLowest`) | `#FFFFFF` | `#12141A` | `#0E1014` | 一级卡片 / 分段列表项本体（SukiSU-Nova `surfaceBright`） |
| `--md-surface-high` (`surfaceContainerHigh`) | `#E4E8F1` | `#262A33` | `#1A1D24` | 顶部状态胶囊、芯片未选底、搜索栏 |
| `--md-surface-highest` (`surfaceContainerHighest`) | `#DCE1EC` | `#313642` | `#242832` | Switch 关轨、进度条底轨 |
| `--md-primary` | `#0B57D0` | `#A8C7FA` | `#A8C7FA` | 主强调色、分组标题、今日高亮 |
| `--md-primary-container` | `#D3E3FD` | `#0842A0` | `#0842A0` | 重点 Hero 卡底色、FAB、本周强提示 |
| `--md-on-primary-container` | `#041E49` | `#D3E3FD` | `#D3E3FD` | `primaryContainer` 上文字与图标 |
| `--md-secondary-container` | `#C2E7FF` | `#004A77` | `#004A77` | 底栏药丸选中胶囊、FilterChip 选中底 |
| `--md-tertiary-container` | `#C4EED0` | `#0F5223` | `#0F5223` | 校园卡/电费/正面状态撞色容器 |
| `--md-error-container` | `#FFDAD6` | `#93000A` | `#93000A` | 临近考试警示、失效状态容器 |
| `--md-outline-variant` | `#C4C7C5` | `#444746` | `#2C2F33` | 极细描边（1px，仅用于 Outlined Chip / Pill） |

### 2.2 形状、层级与动效规范（Shape, Elevation & Expressive Motion）

- **零拟态投影铁律**：在 `data-ui="m3e"` 下，所有 `.raised` / `.raised-sm` / `.inset` 的双向凹凸阴影全部归零（`box-shadow: none`），层级完全由 **色阶对比（Surface Tonal Elevation）** 表达；仅浮层组件（FAB、BottomSheet、Popover 选周弹窗、Floating Navigation Bar）使用极轻的 M3 Elevation 漫射阴影。
- **M3 Expressive 分段圆角列表（核心视觉符号）**：
  - 凡是列表容器（设置项、成绩项、考试分组、今日课程列表）均应用 `.m3-seg-list`：
    - 项间距：`gap: 3px`（露出底层 `--md-bg`）；
    - 首项圆角：`border-radius: 24px 24px 6px 6px`；
    - 中间项圆角：`border-radius: 6px`；
    - 末项圆角：`border-radius: 6px 6px 24px 24px`；
    - 单项圆角：`border-radius: 24px`；
    - **按压形变（Shape Morphing）**：点击瞬间圆角平滑收缩为 `16px`，伴随 `transform: scale(0.985)` 与弹性回弹曲线 `cubic-bezier(0.34, 1.56, 0.64, 1)`。
- **M3 Ripple 水波纹指令（`v-ripple`）**：
  - 在 `web/src/lib/ripple.js` 封装极轻量 Vue 指令（~50 行纯 CSS + `pointerdown` 坐标计算），挂载到卡片、分段列表项、按钮、底栏项、Chip 上，点击即扩散真实圆形半透明水波纹（`currentColor` 12% 透明度），彻底还原原生 Android 手感。
- **字体与字重阶梯（Expressive Typography）**：
  - 大标题（Display / Headline）：加粗紧凑（`font-weight: 700–800; letter-spacing: -0.025em`）；
  - 分组标题（`TitleSmallEmphasized`）：`13px`、`font-weight: 700`、使用 `--md-primary` 色、左缩进 `16px`、下边距 `8px`（完全复刻 SukiSU-Nova `SegmentedColumn`）；
  - 数字统一 `font-variant-numeric: tabular-nums`。

### 2.3 关键组件与五页面 M3E 重构设计

#### 1. 底部导航栏（重构 `Dock.vue`）
- 彻底撤掉 M3E 模式下的 SVG 位移液态玻璃滤镜与五色彩虹高亮；
- 采用 **M3 Expressive Floating Navigation Bar**（居中悬浮胶囊式，视觉最贴近 Android 16 / M3E）：
  - 容器：纯色 `--md-surface-high`（或 `--md-surface`）+ 极轻 Level-2 阴影 + `border-radius: 36px`；
  - 选中态：标志性的 **药丸形 Active Indicator**（`width: 56px; height: 32px; border-radius: 999px; background: var(--md-secondary-container)`），切换时药丸沿弹性曲线缩放展开，图标切换为实心加粗态（`color: var(--md-on-secondary-container)`），文字加粗为 `font-weight: 700`；
  - 未选中态：`color: var(--md-on-surface-variant)`，干净统一。

#### 2. 顶部栏与状态胶囊（重构 `App.vue` 顶栏）
- 保留「概览显示时间与今日课数 / 其余页显示大标题」的清晰结构，视觉升级为 **M3 Expressive Collapsing Top App Bar**；
- 右侧三灯刷新胶囊升级为对标 SukiSU-Nova `HomeStatusImmersiveMaterial.kt` 的 **Status Pill**：
  - `height: 36px; border-radius: 999px; background: var(--md-surface-high); border: 1px solid var(--md-outline-variant)`；
  - 下拉刷新时外圈加载环使用 `--md-primary`，结果态直接切换为 `tertiaryContainer`（成功）/ `errorContainer`（失败）语义色。

#### 3. 通用基础组件升级
- **Switch（`Switch.vue`）**：复刻 SukiSU-Nova `ExpressiveSwitch.kt`——`52×32px` 圆角胶囊轨道；关闭态为 `--md-surface-highest` + `2px solid --md-outline` 描边 + `16px` 小圆点内嵌 `×` 图标；开启态为 `--md-primary` 填满 + `24px` 大圆点（`--md-on-primary`）内嵌 `--md-primary` 色 `✓` 图标，切换时 Thumb 带弹性缩放。
- **Segmented Button（界面设置中的主题/字号/UI风格选择器）**：升级为 M3E **Connected Button Group**——选中段填充 `--md-secondary-container` + 左侧 `✓` 图标，外侧端圆角 `999px`、内侧相邻圆角 `6px`。
- **FilterChip（成绩/考试学期筛选）**：未选态透明底 + `1px solid --md-outline` + `10px` 圆角；选中态 `--md-secondary-container` 无描边 + 左侧 `✓` 图标。
- **BottomSheet（`Sheet.vue`）**：顶部 `28px` 大圆角，`--md-surface-low` 底色，顶部居中 `32×4px` `--md-outline` 拖拽条，遮罩为标准 M3 Scrim（`rgba(0,0,0,0.32)`）。

#### 4. 五大页面逐页改造亮点
- **概览页（`Overview.vue`）**：
  - **首卡（课程状态）**：上课时整卡采用大面积 `--md-primary-container` 撞色容器（极具 Google Calendar / Pixel At a Glance 风格），剩余时间胶囊用 `--md-primary` + `--md-on-primary` 高对比反白；空闲时用 `--md-surface` 净色卡配 `tertiaryContainer` 徽标。
  - **表盘 + 校园卡 + 寝室电费**：表盘外框改为圆润 M3 Tonal 容器（去掉拟态凹凸表盘阴影，指针与时段弧线改用 Monet 主/辅/第三色）；校园卡与寝室电费做成两张紧密拼合的 **横向分段色块卡**（`tertiaryContainer` / `secondaryContainer` 淡彩区分，顺带补齐校园卡占位卡点击跳转登录交互）。
  - **学期进度 & 这一周**：柱状图与缩略格改用 `primary` / `primaryContainer` / `surfaceVariant` 三级纯色柱体。
- **课表页（`Schedule.vue`）**：见[模块二](#三模块二课表页竖屏整周课表--左右滑动日期条自动刷新周次)详述。
- **考试页（`Exam.vue`）**：
  - 每学期分组改为 `.m3-seg-list` 分段圆角列表；左侧日期方块采用 `primaryContainer`（未考）/ `errorContainer`（7 天内临考）/ `surfaceContainerHigh`（已结束）；
  - 右下角（避开底栏）放置标准 **M3 FAB**（`56×56px`，`16px` 圆角，`primaryContainer` 底色）用于「添加手动考试」。
- **成绩页（`Grades.vue`）**：
  - 顶部 4 项 KPI（门数/学分/均分/GPA）改为 `2×2` 大圆角 Tonal 撞色块（GPA 卡使用 `primaryContainer` 视觉聚焦）；
  - 搜索栏升级为标准 **M3 SearchBar**（`height: 52px; border-radius: 999px; background: var(--md-surface-high)`）；
  - 成绩列表改用 `.m3-seg-list` 分段圆角行，分数标签用语义色胶囊（≥90 `tertiaryContainer`、<60 `errorContainer`）。
- **设置页（`Settings.vue` + 二级页）**：
  - 三个分组（同步状态 / 数据管理 / 关于）彻底改为 SukiSU-Nova 风格的 **`SegmentedColumn`（`24dp` 外圆角 + `6dp` 内圆角 + `3px` 间隙 + `primary` 彩色分组标题）**；
  - `InterfacePage.vue` 新增 M3E 专属个性化配置区：
    - **外观风格**：`Material 3 Expressive` / `新拟态（经典）`
    - **动态取色（Material You）**：开关（Android 12+ 可用，实时跟随壁纸）
    - **主题色板**：5 组内置种子色圆形色块（选中带对号与外环）
    - **纯黑深色模式（AMOLED）**：开关（深色下生效）

---

## 三、模块二：课表页竖屏整周课表 + 左右滑动日期条自动刷新周次

### 3.1 当前问题根因

1. `web/src/screens/Schedule.vue` 中 `wide.value = window.innerWidth > window.innerHeight` 将整周网格写死为横屏专属，竖屏只给单日时间轴。
2. `WebState.kt` 的 `snapshot()` 只下发**当前选中周**的 `weekDays`，导致 Web 端拿不到前后周的日期与课程——上方日期条无法做到真正流畅的“左右滑动切周”（若每次滑一格都等桥接往返重建整份 JSON，会产生明显卡顿和回弹撕裂）。
3. `WebState.kt` 用课表选中的 `weekIndex` 同时计算了 `todayLessons` 和概览页的 `weekDays`，导致课表一翻周，概览页就误显示“今天没有课”。

### 3.2 数据层改造（顺带根治翻周污染概览 Bug）

在 `WebState.kt` 与 `WebBridge.kt` 中做一次干净的数据解耦：

1. **分离「今天所在周」与「课表查看周」**：
   - `todayLessons`、`next`、`overviewWeekDays`（供概览「这一周」使用）**永远按 `data.currentWeek`（今天所在周）计算**，彻底不受课表翻周影响。
2. **新增 `allWeeks` 轻量周表数组**：
   - `WebState.snapshot()` 一次性输出整学期所有周（通常 16–20 周，总计约 150–250 节课，JSON 增量仅 ~20–30 KB）：
     ```json
     "allWeeks": [
       {
         "no": 1,
         "start": "2026-09-01",
         "end": "2026-09-07",
         "days": [
           { "date": "2026-09-01", "weekday": 1, "label": "周一", "isToday": false, "lessons": [...] }
         ]
       }
     ],
     "weekIndex": 12
     ```
   - `mock.js` 同步补齐多周 mock 数据（至少生成前 2 周 + 本周 + 后 3 周），保证浏览器预览可直接调试左右滑周。
3. **桥接新增绝对索引接口 `setWeekIndex(index: Int)`**：
   - 替代容易竞态错位的相对偏移 `stepWeek(delta)`：用户在 Web 端快速连滑 3 周后，Web 本地立即以 60fps 渲染目标周，滑动静止后调用一次 `B.setWeekIndex(idx)` 静默同步回原生持久化（原生侧可对相同 `weekIndex` 跳过冗余重推，避免打断前端滚动惯性）。

### 3.3 上方日期条：可左右滑动分页 + 右上角「第 X 周」实时自动刷新

#### 视觉与布局结构
- **顶栏（Top Bar）**：
  - 左侧：学期小标（如 `2026-2027 秋`）+ **竖屏视图切换胶囊**（M3E Connected Segmented Button：`周` / `日`，横屏时自动隐藏该切换、恒定整周）；
  - 右侧：M3E 药丸按钮 **`第 X 周 ▾`**（若当前不在本周，左侧附带一个极简药丸 **`回本周`**，一点直接丝滑滚回 `todayNo` 所在周）。
- **可左右滑动日期条（`WeekStripPager`）**：
  - 结构为一个横向滚动的分页容器（`display: flex; overflow-x: auto; scroll-snap-type: x mandatory; scrollbar-width: none`），内部横向平铺整学期 `allWeeks.length` 页；
  - **每一页**（`flex: 0 0 100%; scroll-snap-align: start; scroll-snap-stop: always`）包含：
    - 当处于 **周视图** 时，最左侧预留与下方时间列完全等宽的 **`32px` 月份角标列**（显示该周周一所在月份，如 `11月`），右侧均分 **7 列**（周一~周日，和下方 7 列课表网格**像素级垂直对齐**！）；
    - 当处于 **日视图** 时，整行均分 **7 列**（点击任意一天立即切换下方单日时间轴，选中日用 M3 `primary` 实心圆/圆角胶囊标出，今日用 `primaryContainer` 描边或圆点标出）。
  - 每一天格内包含：**星期单字**（一~日）+ **日期数字**（26）+ **有课圆点指示**（`4px` 圆点，有课即显）。

#### 滑动联动与右上角实时刷新机制
1. **滑动中实时计算当前周**：
   - 监听日期条容器的 `scroll` 事件（`passive: true` + `requestAnimationFrame` 节流）：
     ```js
     const pageWidth = stripEl.clientWidth
     const idx = Math.max(0, Math.min(allWeeks.length - 1, Math.round(stripEl.scrollLeft / pageWidth)))
     ```
   - 只要 `idx` 跨过中线发生变化（例如从第 12 周滑到第 13 周）：
     - **右上角「第 X 周」立即自动刷新为「第 13 周」**（配合 160ms 轻量纵向数字滚动过渡动效）；
     - 触发一次轻触觉反馈 `B.haptic('toggle')`；
     - 下方课表内容同步更新为第 13 周数据（周视图直接切整周网格，日视图保持相同星期索引或在本周优先选中今天）。
2. **滑动结束持久化**：
   - 在 `scrollend`（兼容兜底：最后一次 `scroll` 后 `120ms` 防抖）时，调用 `B.setWeekIndex(activeWeekIndex)` 通知原生记住当前周。
3. **双向同步闭环**：
   - 点击右上角「第 X 周」弹出 M3E **周次选择 BottomSheet**（4 列网格，本周标实心圆圈，已过周低饱和，当前查看周高亮），点选第 N 周后：调用 `stripEl.scrollTo({ left: (N - 1) * pageWidth, behavior: 'smooth' })`，日期条与课表平滑滑过去；
   - 点击「回本周」按钮同理平滑滚回 `todayWeekIndex`；
   - 从概览页「学期进度」点击某一周跳来时，挂载后直接 `scrollLeft = targetIndex * pageWidth` 瞬时定位到该周（无多余滚动闪烁）。
4. **手势防冲突细节**：
   - 在日期条容器上设置 `touch-action: pan-x`，在课表网格滚动区设置 `touch-action: pan-y`；
   - `App.vue` 的下拉刷新 `onTouchMove` 增加方向锁判断（当横向位移 `|dx| > |dy|` 时直接放弃下拉判定，不吞掉日期条和课表的横向滑动）。

### 3.4 竖屏整周课表网格设计（解决窄屏可读性难题）

竖屏手机宽度约 `360–412px`，去掉左右 `10px` 页边距后可用宽度约 `340–392px`，必须精细设计才能做到**信息完整、不拥挤、有浓厚 M3 质感**：

| 布局区域 | 横屏整周（现有优化） | 竖屏整周（全新设计） |
| :--- | :--- | :--- |
| **外容器左右边距** | `24px` | 缩窄至 `8px–10px`（最大化利用屏幕宽度） |
| **左侧时间列宽** | `58px`（开始/结束两行） | **`32px`**（上方显示节次号 `1` `3` `5` 加粗，下方小字 `08:00` 9.5px 等宽） |
| **7 列日格宽** | 均分（每列 90px+） | 均分（每列约 `44–50px`），**与上方滑动日期条 7 天严格上下对齐**；并支持设置开关「自动隐藏无课周末」（开启且周六日无课时自动切为 5 列，每列宽至 `64–70px`！） |
| **纵向时间轴比例** | `timeline.js` 按分钟定位 + 午休压扁 | 复用 `timeline.js`，但为竖屏提供独立缩放参数（每两小节槽高约 **`92–108px`**，确保多行课名+教室完整展示，超出整屏支持流畅纵滚） |
| **课程块样式（M3E）** | 单行截断 + 细描边 | **柔和 M3 色彩容器块**（`border-radius: 10px`，纯色淡彩底 + 高对比深色字，无生硬描边；**允许最多 3–4 行自然折行**，优先展示完整课名 + `@教室简称` 如 `@DE201`）；正在上的课使用高饱和实色描边 + 脉冲小圆点 + 实时时间横线 |
| **点击交互** | 无弹窗 | **点击任意课程块弹出 M3 BottomSheet 课程详情卡**：展示完整课程名、任课教师、完整校区与教室、节次、精确起止时间、当前状态（进行中/剩余分钟），并支持一键“记一场该课程的考试”（跳转考试页预填课程名） |

---

## 四、模块三：桌面课表小组件 UI 焕新与体验优化

### 4.1 现状问题逐项诊断

基于对 `ScheduleWidget.java`、`WidgetRows.java`、`WidgetService.java`、`schedule_widget.xml`、`schedule_widget_wide.xml`、`schedule_widget_lesson.xml` 及 `drawable/` 的逐行检查，当前小组件存在 6 个明显短板：

1. **缺失深色模式适配（严重视觉问题）**：`drawable-v31/widget_background.xml` 固定引用 `@android:color/system_neutral1_50` 且没有 `drawable-night-v31`；`schedule_widget_lesson.xml` 文字写死 `@android:color/primary_text_light`——深色模式下小组件刺眼全白，与深色桌面极不协调。
2. **风格割裂、缺乏 M3 质感**：标题采用 `serif` 衬线体 + 硬编码薄荷绿 `#3D9A6C`，圆角硬编码 `18dp`（未对齐 Android 12+ 系统圆角 `@android:dimen/system_app_widget_background_radius`），所有课程行同色无层次。
3. **窄卡（2×3）与宽卡（4×3）共用同一份三行堆叠项**：4×3 宽卡右侧大片空白浪费，纵向却只塞得下很少几节课。
4. **缺少课程时间感知（核心痛点）**：下午打开手机时，上午已经上完的 2–3 节课仍然霸占 2×3 卡片顶部，真正下一节要去的教室被挤到屏幕外看不见。
5. **缺少周次与课量上下文**：抬头只写 `11/26 周四`，不知道今天是第几周、今天共几节 / 还剩几节。
6. **无法从小组件进入 App**：全卡所有点击只触发换天，想查看整周课表或成绩必须另找桌面图标。

### 4.2 架构决策：坚持并深化原生 `RemoteViews`（不盲目引入 Glance）

- **理由**：现有 `ScheduleWidget.java` 已经把 **HyperOS / 小米桌面延迟重建 Bug（`push + 400ms postPush`）**、**ListView 空白区触摸死区（`wrap_content`）**、**多实例独立 `requestCode` 与 `Uri` 隔离** 全部踩平验证过；引入 Jetpack Glance 会增加约 1.5–2MB APK 体积且在国产定制 ROM 上容易重演刷新失效问题。
- **方案**：**100% 沿用并保护现有稳定推送底座**，通过 Android 12+ 动态资源系统（`values-v31` / `values-night-v31` / `drawable-v31` / `drawable-night-v31`）+ 差异化行布局（`2×3` 紧凑布局 / `4×3` 时间轴布局）+ 课程状态智能分层，做出纯正的 **Google Material You / M3 Expressive 桌面小组件**。

### 4.3 新版小组件视觉与布局设计

#### 1. 完整 Material You 动态取色 + 明暗双色体系

新增资源目录：`res/values/colors_widget.xml`、`res/values-night/colors_widget.xml`、`res/values-v31/colors_widget.xml`、`res/values-night-v31/colors_widget.xml`：

| 视觉角色 | Android 12+ 浅色（Monet） | Android 12+ 深色（Monet） | Android 8–11 浅/深兜底 |
| :--- | :--- | :--- | :--- |
| **外框背景** | `system_neutral1_50` | `system_neutral1_900` | `#F4F6FA` / `#1B1D23` |
| **课程卡背景（普通）** | `system_neutral1_0`（纯白） | `system_neutral1_800` | `#FFFFFF` / `#262932` |
| **课程卡背景（正在上课）** | `system_accent1_100` | `system_accent1_700` | `#D3E3FD` / `#0842A0` |
| **课程卡背景（已结束）** | `system_neutral1_100`（淡化） | `system_neutral1_850`（低对比） | `#EAECEF` / `#20232B` |
| **日期主标题** | `system_neutral1_900` | `system_neutral1_50` | `#1C1F26` / `#ECEEF4` |
| **周次/次要文字** | `system_neutral2_600` | `system_neutral2_300` | `#5F6678` / `#A3AAB8` |
| **今日/明日切换胶囊底** | `system_accent1_600`（今日）/ `system_accent2_100`（明日） | `system_accent1_200`（今日）/ `system_accent2_700`（明日） | `#0B57D0` / `#A8C7FA` |
| **外框/内卡圆角** | `@android:dimen/system_app_widget_background_radius` / `14dp` | 同左 | `24dp` / `14dp` |

#### 2. 顶部 Header 重设计（去掉 serif，换现代几何无衬线）

```text
┌─────────────────────────────────────────────┐
│  11/26 周四                     [ 今日 ⇄ ]   │
│  第13周 · 剩 2 节                            │
├─────────────────────────────────────────────┤
```

- **左侧（点击直接打开 App 并定位到课表页）**：
  - 第一行：`11/26 周四`（`sans-serif-medium` 加粗，日期清晰醒目，宽卡 `20sp`，窄卡 `16sp`）；
  - 第二行：`第13周 · 共4节` 或 `第13周 · 剩2节`（`11sp`，`onSurfaceVariant`，一眼掌握周次与进度）。
- **右侧（点击立即在今日/明日间切换）**：
  - M3 药丸按钮：`今日 ⇄` / `明日 ⇄`（加小切换符号直观提示“可点击换天”，今日用实心主色胶囊，明日用柔和次级容器色胶囊，视觉上一眼区分当前看的是今天还是明天）。

#### 3. 两套差异化课程行布局（`WidgetService.java` 真正启用 `wide` 参数）

之前 `WidgetService.java` 里已经预留了 `boolean wide` 参数但未启用，这次直接落地两套精雕细琢的行模板（并配合 3 种状态样式 `getViewTypeCount() = 3`：进行中 / 待上 / 已结束）：

- **A. 2×3 窄卡布局（`schedule_widget_lesson_compact.xml`）**：
  ```text
  ┌──────────────────────────────┐
  │ ┃ 高等数学 A(2)      [上课中] │  ← 左侧 3.5dp 课程色竖条 + 单行加粗课名
  │ ┃ 08:00 · 教三 302           │  ← 合并精简副行（仅占 2 行，单屏可见 4 门课）
  └──────────────────────────────┘
  ```
- **B. 4×3 宽卡布局（`schedule_widget_lesson_wide.xml`）**：
  ```text
  ┌──────────────────────────────────────────────────────┐
  │ 08:00  ┃  高等数学 A(2)                     [进行中]  │
  │ 09:40  ┃  教三 302 · 01-02节                          │
  └──────────────────────────────────────────────────────┘
  ```
  - 左侧固定 `46dp` 等宽时间列（上方开始时间加粗，下方结束时间弱化）；
  - 中间 `4dp` 圆角彩色竖条（**复用与 Web `format.js` 完全一致的 `courseTone` 6 色哈希算法**，保证同一门课在 App 里是什么颜色，在桌面小组件里就是什么颜色）；
  - 右侧课程名 + 地点/节次，右侧状态胶囊仅在「进行中」或「下一节」时出现，干净克制。

#### 4. 智能课程状态与排序优化（解决“下午满屏都是上午已上完的课”）

在 `WidgetRows.java` 中升级数据模型 `Row`（新增 `startTime`, `endTime`, `sectionLabel`, `toneIndex`, `state: ONGOING | UPCOMING | ENDED`）与 `WeekMeta`（提取 `snapshot.json` 中的 `currentWeek`）：

- **今日视图智能排序（核心体验提升）**：
  - 自动按时间判断每节课状态：`now >= start && now < end` → **进行中**；`now < start` → **待上**；`now >= end` → **已结束**；
  - 将 **「进行中 + 待上」置顶排列**，已结束的课沉底并自动视觉降噪（低对比底色 + 灰字，提示已上完）；
  - 如果今天所有课都已上完：顶部提示「今日 4 节课已全部结束」，空态卡友好提示「明日还有 N 节课 · 点右上角切换明日」；
  - 如果当天本来就没课：居中展示简洁 M3 图标 + 「今天没课 / 好好休息」+ 副文案「明天 N 节课（08:00 首节）」。
- **交互热区清晰分工**：
  - 点击右上角「今日 ⇄ / 明日 ⇄」胶囊、或列表下方空白区域 → **切换今日/明日**（保留原有便捷换天体验与 `wrap_content` 机制）；
  - 点击顶部左侧日期区域、或点击具体课程行 → **直达 App 主界面**（`PendingIntent.getActivity` 启动 `MainActivity`，可携带 `extra_route = "schedule"` 直接落到课表页）。
- **准点状态刷新优化**：
  - 保留原有 `updatePeriodMillis = 1800000`（30 分钟周期）+ App 内数据更新/启动时调用 `ScheduleWidget.refresh(context)`；
  - 在 `AndroidManifest.xml` 中为 `ScheduleWidget` 补充监听 `ACTION_DATE_CHANGED` / `ACTION_TIMEZONE_CHANGED` 广播，解决过零点后小组件停留昨天的延迟问题。

---

## 五、分阶段实施路线与文件改动清单

为了保证每一步可编译、可预览、可回归，建议按 **4 个清晰阶段** 顺序推进：

### Phase 1：数据解耦与原生 Monet 色彩通道（Kotlin 侧基础设施）
- **新增** `app/src/main/java/com/luolit/app/ui/theme/MonetPalette.kt`：Android 12+ 动态取色提取 + 5 套内置种子色 M3 调色板 + AMOLED 模式 + 输出标准 CSS Token Map。
- **修改** `app/src/main/java/com/luolit/app/data/Store.kt` & `TaskViewModel.kt`：新增持久化偏好 `uiStyle`（默认 `M3E`，可选 `Neo`）、`dynamicColor`（默认 `true`）、`seedColor`、`amoled`、`scheduleViewMode`（竖屏默认 `week` / `day`）、`hideEmptyWeekend`。
- **修改** `app/src/main/java/com/luolit/app/ui/web/WebState.kt`：
  - 修复翻周污染概览 Bug（`todayLessons` / `overviewWeekDays` 固定使用 `currentWeek`）；
  - 新增 `allWeeks` 全学期轻量数组、`weekIndex`、以及 `palette` / `uiStyle` 等字段。
- **修改** `app/src/main/java/com/luolit/app/ui/web/WebBridge.kt` & `WebShell.kt`：
  - 新增 `setWeekIndex(index)`、`setUiStyle(style)`、`setDynamicColor(on)`、`setSeedColor(id)`、`setAmoled(on)`；
  - `WebShell.kt` 背景同步适配 M3E 纯色 `surfaceContainer`。

### Phase 2：高浓度 Material Design 3 Expressive 界面系统（Web 侧）
- **新增** `web/src/styles/m3e.css`：完整 M3E 设计系统样式表（作用域 `[data-ui="m3e"]`，不破坏原 `neo.css`，实现双 UI 无缝切换）。
- **新增** `web/src/lib/ripple.js`：轻量 MD3 Ripple 水波纹 Vue 指令。
- **修改** `web/src/components/Dock.vue`、`Switch.vue`、`Sheet.vue`：在 M3E 模式下渲染药丸 Active Indicator 导航栏、带 `✓/×` 图标的 Expressive Switch、28dp 圆角 BottomSheet。
- **修改** `web/src/App.vue`、`Overview.vue`、`Exam.vue`、`Grades.vue`、`Settings.vue`、`InterfacePage.vue`：
  - 接入 `palette` CSS 变量注入与 `v-ripple`；
  - 列表全面升级为 SukiSU-Nova 同款 `.m3-seg-list` 分段圆角列表；
  - 界面设置补齐外观风格 / 动态取色 / 种子色板 / AMOLED 开关。

### Phase 3：课表页竖屏整周网格 + 滑动日期条联动（Web 侧 + 桥接联调）
- **修改** `web/src/screens/Schedule.vue` & `web/src/lib/timeline.js` & `web/src/lib/mock.js`：
  - 实现整学期横向 `scroll-snap` 滑动日期条（每页一周 7 天，周视图下与下方 7 列严格对齐）；
  - 滚动中通过 `rAF` 实时计算周次并刷新右上角「第 X 周」+「回本周」胶囊 + 触感反馈；
  - 实现竖屏整周 7 列（及可选无课周末折叠为 5 列）网格 + 32px 紧凑时间列 + 多行折行 M3 课程色块 + 实时时间指示线；
  - 实现点击课程块弹出 M3 课程详情 BottomSheet；
  - 修复 `App.vue` 下拉刷新与课表横向滑动的手势方向锁。

### Phase 4：桌面课表小组件 M3E 重构（Android Widget 侧）
- **新增** `res/values/colors_widget.xml`、`res/values-night/colors_widget.xml`、`res/values-v31/colors_widget.xml`、`res/values-night-v31/colors_widget.xml`（完整明暗 + Material You 动态色）。
- **新增/更新** `res/drawable*/widget_*.xml`（系统大圆角背景、普通/进行中/已结束三态内卡、6 色圆角课程竖条、今日/明日双态胶囊）。
- **更新** `res/layout/schedule_widget.xml`、`schedule_widget_wide.xml`，**拆分** `schedule_widget_lesson_compact.xml`（2×3 紧凑两行）与 `schedule_widget_lesson_wide.xml`（4×3 时间轴卡片）。
- **升级** `WidgetRows.java`、`WidgetService.java`、`ScheduleWidget.java`、`MainActivity.kt`：
  - 课程状态判定（进行中 / 待上 / 已结束）+ 智能置顶未上完课程 + `courseTone` 同源 6 色哈希 + 周次与余课统计；
  - 区分“点胶囊/空白换天”与“点日期/课程进 App 课表页”；
  - 完整保留 HyperOS `400ms` 延迟补推与 `wrap_content` 机制；
  - 在 `AndroidManifest.xml` 增加跨天日期变更广播监听并补充单测验证。

---

## 六、需要确认的决策点

在正式动代码之前，有 4 个产品偏好建议先拍板（括号内为本方案的默认推荐项）：

1. **M3E 落地路线与双 UI 保留**：
   - 默认推荐：**路线 A（WebShell + 原生 Monet 注入）**，默认启用 **Material 3 Expressive**，同时在「设置 → 界面」保留切回原版「新拟态」的开关（对标 SukiSU-Nova 双 UI）；
   - 备选：彻底移除新拟态只保留 M3E，或采用路线 B 全面迁回纯原生 Compose。
2. **竖屏课表的默认视图与周末列策略**：
   - 默认推荐：竖屏默认进入 **整周课表**（顶栏可一键切到单日时间轴），且默认 **7 列对齐上方滑动日期条**，同时提供开关「该周周末无课时自动收起周末列（变 5 列更宽）」。
3. **课表翻周手势范围**：
   - 默认推荐：**上方日期条可左右滑动翻周**，同时**下方课表主体区也支持左右横滑翻周**（与日期条双向同步，右上角「第 X 周」实时刷新）。
4. **桌面小组件点击行为**：
   - 默认推荐：**点右上角「今日 ⇄ / 明日 ⇄」胶囊或下方空白区 → 切换今日/明日**；**点左上角日期区或具体课程卡片 → 直接打开 App 课表页**（若更习惯原版“全卡点哪都只换天、绝不进 App”，也可以保留纯换天模式）。
