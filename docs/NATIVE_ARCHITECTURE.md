# 原生界面架构

> 状态：原生迁移期。旧 Web 主界面、Vue 源码、Neo 主题和旧 Compose 页面已删除。
> 当前主入口是 Kotlin + Compose + Material 3 Expressive 导航壳；成绩页已原生，其余页面显示迁移占位。

## 1. 目标与边界

应用内界面全部使用 Kotlin + Jetpack Compose + Material 3 Expressive。

保留 WebView 的场景只有学校 CAS / 一校通 / 学工网页登录。那些页面学校随时会改，原生重写没有收益，也不模拟浏览器行为。

业务层不推倒。`data/` 的网络、认证、解析、成绩统计、WebDAV、电费、查寝逻辑继续复用；表现层不再维护第二套 Web 实现。

## 2. 当前模块图

```text
:app
 ├── :core:designsystem       已建立
 ├── model/                   外观偏好等纯状态模型（未来抽 :core:model）
 ├── feature/grades/          成绩页垂直切片（未来抽 :feature:grades）
 ├── ui/native/               M3E 主导航壳与迁移占位页
 ├── ui/TaskViewModel.kt      当前全局状态源（未来按领域拆分）
 └── data/ login/ notify/ widget/
```

目标依赖方向：

```text
app → feature → core:data → core:model
app → feature → core:designsystem
core:designsystem 不依赖任何业务模块
feature 之间不互相依赖
```

硬规则：

- 新 composable 只接收不可变 UI 状态与回调，不在 UI 层发网络请求。
- data 类型不得进入 composable 参数；由 mapper 转换为 UI 模型。
- `core:designsystem` 不 import 任何业务模块。
- 不再创建 WebShell、Vue、Neo 或第二套主题实现。

## 3. 当前主入口

`MainActivity` 只做四件事：

1. 创建正式 `Store` 与 `TaskViewModel`。
2. 同步系统深浅色。
3. 应用 `LitTheme`。
4. 渲染 `NativeApp`。

`ui/native/NativeApp.kt` 提供五个一级目的地：

| 目的地 | 当前状态 |
|---|---|
| 概览 | 迁移占位 |
| 课表 | 迁移占位 |
| 考试 | 迁移占位 |
| 成绩 | 已原生，读取真实 Store / TaskViewModel 状态 |
| 设置 | 迁移占位 |

外部通知和小组件通过 `MainActivity.EXTRA_ROUTE` 跳转，`NativeApp` 将 `overview` / `schedule` / `exam` / `grades` / `settings` 映射到对应目的地。

## 4. 成绩页垂直切片

```text
app/src/main/java/com/luolit/app/feature/grades/
 ├── GradesUiState.kt     不可变 UI 模型
 ├── GradesMapper.kt      当前全局 UiState → GradesUiState
 └── GradesScreen.kt      无状态 Compose 页面 + 浅色/深色 Preview
```

复用纯逻辑：

- `activeGradeTerm`：失效学期回退到全部。
- `visibleGradeTerms`：学期与搜索过滤。
- `gradeStatFor`：统计口径跟随显示范围。

当前限制：mapper 仍读取全局 `UiState`，尚未建立独立 `GradesRepository` 和 `GradesViewModel`。这是下一个结构重构点，不先继续堆页面。

调试入口（仅 debug 包）：

```bash
adb shell am start -n com.luolit.lite/com.luolit.app.debug.NativeUiActivity
```

`NativeUiActivity` 直接使用正式 `Store` 与 `TaskViewModel`，看到的是真实数据，不是演示假数据。

## 5. 设计系统

模块：`:core:designsystem`

```text
theme/
 ├── Theme.kt       MaterialExpressiveTheme + 动态取色 + LocalSpacing
 ├── Color.kt       Light / Dark 兜底色板
 ├── Type.kt        类型阶梯
 └── Shape.kt       圆角 token
component/
 └── Components.kt  LitCard / LitSectionHeader / LitLoading
```

规则：

- Android 12+ 默认动态取色；低版本使用品牌兜底。
- 动效统一 `MotionScheme.expressive()`。
- 间距只读 `LitTheme.spacing`。
- 卡片使用 M3 surface 与 shape，不再使用拟态阴影。
- 页面优先使用 Material3 原生组件，不重复造按钮、导航、刷新和浮层。

## 6. 下一步结构重构

在继续迁移页面前，优先完成以下解耦：

1. 建立 `:core:model`，抽出成绩、课程、考试等纯数据模型。
2. 建立 `:core:data`，封装 Store、Repository 和网络客户端。
3. 为成绩页建立 `GradesRepository` 接口与独立 ViewModel，移除 mapper 对全局 `UiState` 的依赖。
4. 拆分 `TaskViewModel`，按概览、课表、考试、成绩、设置等领域边界拆开。
5. 将 `feature/grades` 抽成独立 Gradle 模块。

## 7. 页面迁移顺序

| 顺序 | 页面 | 验证重点 |
|---|---|---|
| 1 | 成绩 | 已完成基础垂直切片 |
| 2 | 考试 | 列表、编辑浮层、表单与学期筛选 |
| 3 | 课表 | 复杂手势、横屏、密度自适应 |
| 4 | 概览 | 多卡片聚合与信息层级 |
| 5 | 设置 | 8 个子页、偏好写入与账户操作 |

每页完成定义：

1. UI 状态与 mapper 有纯单测。
2. 至少浅色、深色、大字号三个 Preview。
3. 真机验证返回键、旋转、下拉刷新、空态、登录失效态。
4. 不保留旧 Web 或第二套原生入口。

## 8. 验证命令

```powershell
$env:GRADLE_USER_HOME = "W:\packages\gradle"
$env:JAVA_HOME = "D:\Software\jdks\jdk-21.0.13.1+2"

& "W:\packages\gradle\gradle-9.9.3\bin\gradle.bat" :app:assembleDebug
& "W:\packages\gradle\gradle-9.9.3\bin\gradle.bat" :app:testDebugUnitTest
& "W:\packages\gradle\gradle-9.9.3\bin\gradle.bat" :core:designsystem:assembleDebug
```

当前基线：AGP 9.5.3 / Kotlin 2.5.0（AGP 内置）/ Compose BOM 2026.12.00 / Gradle 9.9.3 / compileSdk 37.2。
