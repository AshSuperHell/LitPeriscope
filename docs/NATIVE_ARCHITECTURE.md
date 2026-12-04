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
 ├── :core:designsystem       M3E 设计系统
 ├── :core:model              课表/考试/成绩快照模型、学期代码、绩点与成绩范围纯逻辑
 ├── :core:data               Repository 端口、快照文件存储与统计重算
 ├── model/                   外观偏好等纯状态模型
 ├── feature/grades/          成绩页 UI、mapper、独立 ViewModel
 ├── ui/native/               M3E 主导航壳与迁移占位页
 ├── ui/TaskViewModel.kt      尚未迁移业务的全局状态源
 └── data/ login/ notify/ widget/
```

目标依赖方向：

```text
app → feature → core:data → core:model
app → feature → core:designsystem
app → data（迁移期基础设施适配）
core:designsystem 不依赖任何业务模块
core:model 不依赖 Android UI 或 app
core:data 不依赖 app / TaskViewModel
feature 之间不互相依赖
```

硬规则：

- 新 composable 只接收不可变 UI 状态与回调，不在 UI 层发网络请求。
- data 类型不得进入 composable 参数；由 mapper 转换为 UI 模型。
- `core:designsystem` 不 import 任何业务模块。
- 不再创建 WebShell、Vue、Neo 或第二套主题实现。

## 3. 当前主入口

`MainActivity` 只做四件事：

1. 创建正式 `Store`、`TaskViewModel` 与 `StoreGradesRepository`。
2. 创建独立 `GradesViewModel`，同步系统深浅色。
3. 应用 `LitTheme`。
4. 渲染 `NativeApp`，成绩页使用独立状态。
5. 消费成绩页登录请求，启动学校 WebView 登录页并把 Cookie 交回 `TaskViewModel`。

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
 ├── GradesMapper.kt      GradesRepositoryState + 页面选择 → GradesUiState
 ├── GradesViewModel.kt   查询、学期、刷新与登录请求的独立状态源
 └── GradesScreen.kt      无状态 Compose 页面 + 浅色/深色 Preview

core/data/.../GradesRepository.kt
 └── GradesRepository     成绩数据端口，不暴露 Store / Snapshot / 网络类型

app/src/main/java/com/luolit/app/data/StoreGradesRepository.kt
 └── StoreGradesRepository 本地 Store 适配 + 成绩接口独立刷新

core/model/.../Snapshot.kt
 └── Lesson / Week / Exam / TimetableData / Snapshot 等纯快照模型

core/data/.../SnapshotStorage.kt
 └── SnapshotStorage 端口 + FileSnapshotStorage 文件实现

core/data/.../SnapshotRecalculator.kt
 └── 读回快照后按当前口径重算成绩统计
```

复用纯逻辑：

- `activeGradeTerm`：失效学期回退到全部。
- `visibleGradeTerms`：学期与搜索过滤。
- `gradeStatFor`：统计口径跟随显示范围。

当前限制：快照模型、快照文件读写和成绩统计重算已经迁入核心模块；`Store` 仍保留偏好、账号与登录态，`LitApi` / `DataService` 仍在 app 中，`StoreGradesRepository` 是迁移期适配器。下一步迁移网络与数据服务基础设施，而不是继续堆页面。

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

成绩页解耦与快照持久化迁移已完成，后续按以下顺序继续：

1. 将 `LitApi`、`DataService` 等网络与取数基础设施逐步迁入 `:core:data`；`Store` 暂时保留偏好、账号和登录态门面。
2. 拆分 `TaskViewModel`，按概览、课表、考试、设置等领域边界拆开。
3. 将 `feature/grades` 抽成独立 Gradle 模块，并添加模块依赖约束。
4. 以成绩页为模板迁移考试页，再处理课表、概览和设置。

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
& "W:\packages\gradle\gradle-9.9.3\bin\gradle.bat" :core:model:assembleDebug :core:data:assembleDebug
& "W:\packages\gradle\gradle-9.9.3\bin\gradle.bat" :core:data:testDebugUnitTest
```

当前基线：AGP 9.5.3 / Kotlin 2.5.0（AGP 内置）/ Compose BOM 2026.12.00 / Gradle 9.9.3 / compileSdk 37.2。

本轮验证：`:app:testDebugUnitTest` 376 个用例 + `:core:data:testDebugUnitTest` 10 个用例，合计 386 个，0 失败、1 跳过；`:app:assembleDebug` 成功。快照文件兼容与统计重算已有独立单测，真机覆盖安装验证待设备重新连接后补做。
