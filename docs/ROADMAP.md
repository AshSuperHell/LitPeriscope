# 洛理Lite 路线图

> 更新于 2026-12-04。这份文档回答一个问题：**从「成绩页已经跑通」到「五个页面全部原生」之间，还差什么，按什么顺序做。**
>
> **已经查实的缺陷不写在这里，写在 [`DEFECTS.md`](./DEFECTS.md)。** 那份带证据
> （文件 + 行号 + grep 命令），会随修复更新；这份是推进计划，标记「已完成」不代表
> 没有遗留问题 —— 概览卡片编排就是一个例子：模型和存储早做完了，编辑入口至今没有。

## 一、当前位置

已经完成的部分不是试验品，是后续所有页面的模板：

| 层 | 状态 | 说明 |
|---|---|---|
| 构建 | 完成 | Kotlin 2.5 / AGP 9.5.3 / Gradle 9.9.3 / compileSdk 37.2，依赖清单集中在 `libs.versions.toml` |
| 设计系统 | 完成 | mochi-compose 0.3.0 + mochi-icons（Ionicons 8.1）。`LitTheme` 只做深浅色翻译，`LitIcons` 收语义名，`LitIconTile` 供行首图标块 |
| 核心模型 | 完成 | `:core:model` 纯 Kotlin，含快照、成绩、学期代码、统计口径（`GradeStats.statOf` 是唯一入口） |
| 快照持久化 | 完成 | `:core:data` 的 `SnapshotStorage` / `FileSnapshotStorage` / `SnapshotRecalculator` |
| 成绩页 | 完成 | 数据层、ViewModel、Mapper 三段解耦，Mochi 全组件实现，真机验证过滚动、搜索、下拉刷新、深色 |
| 考试页 | 完成 | 教务 + 手动合并、学期筛选、表单增删改；真机跑真实数据验证过（2026-12-04） |
| 课表页 | 完成 | 按天卡 + 时间轴一套形态，周次下拉、回到本周、正在上课/已上完；真机验证过深色、大字号、空周（2026-12-04） |
| 概览页 | 完成 | 六张卡片按 `OverviewLayout` 渲染，校园卡 / 电费 / 澡堂 / 查寝四块接入；真机验证「未绑卡不再弹登录页」与只读态（2026-12-04） |
| 设置页 | 完成 | 首页五个分组入口 + 五张分组页；`UiStyle` / `SeedPreset` 已删。真机验证点余额卡落账户页、统一身份重新绑定（2026-12-04） |

**技术债的准确位置**（这是路线图要解决的全部问题）：

| 文件 | 行数 | 问题 |
|---|---|---|
| ~~`ui/TaskViewModel.kt`~~ | ~~1773~~ → 538 | 已缓解：教务、校园卡、电费、澡堂、查寝、外观、提醒、更新各有 Controller。剩下的是跨页共享状态与生命周期动作 |
| `data/Store.kt` | 964 | 偏好、账号、登录态、快照读写混在一起（**未动**） |
| ~~`ui/CampusCardController.kt`~~ | ~~959~~ | 已拆成 `data/campus/` 下四个类（Card / Power / Sso / Coordinator） |
| ~~`ui/OverviewLogic.kt`~~ | ~~738~~ | 已搬进 `feature/overview/`，且被概览页真实调用 |
| ~~`data/WebDav.kt`~~ | ~~594~~ | 已迁入 `core:data/sync/` |
| ~~`ui/BathController.kt` / `CheckinController.kt` / `EduAuthController.kt`~~ | ~~455 / 420 / 173~~ | 已分别迁到 `data/campus/`、`data/checkin/`、`data/edu/` |
| ~~`data/LitApi.kt` / `DataService.kt`~~ | ~~257 / 336~~ | 已迁入 `core:data/net/` 与 `core:data/jw/`；`:core:data` 现在有完整网络与解析 |
| ~~`PreferenceStore.haptics`~~ | — | 已解决：连同字号、AMOLED、dock、课表视图/天数/隐藏空周末一起删了 —— 七项都是「有读写、有同步、没有消费方」 |
| ~~`ui/NavLayout.kt` + `navOrder/Hidden`~~ | — | 已解决：界面层从来没读过（标签走 `MochiTabScaffold`，二级页走字符串路由），整套死系统已删 |
| `overviewOrder/Hidden` | — | 这一对**是真在用的**（概览页按它决定卡片顺序与显隐），但**编辑入口至今没有**，见 `DEFECTS.md` D2 |

## 二、目标形态

```text
:app                    组装根：Application、导航壳、桌面小组件、feature/* 各页
:core:model             纯 Kotlin 模型（无 Android 依赖）
:core:data              网络、认证、解析、持久化、仓库实现
:core:designsystem      Mochi 主题 + 图标语义层 + 共用色板
```

依赖方向单向：`:app → :core:*`，`:core` 之间只按 `designsystem` 独立、`model ← data` 排。

**为什么 `feature` 没拆成独立 Gradle 模块**：每个页面都要读好几个 Controller 的
`StateFlow`，拆成模块后要么给每个 Controller 建一遍端口接口，要么让 `:feature:*`
依赖 `:app`（反向）。现在的做法是 `:app` 内的 `feature/` **包**，由
`FeatureBoundaryTest` 守住同样的边界 —— 它检查 `feature` 下任何文件
**不 import `com.luolit.app.data`**。等到模块边界真能带来编译期收益（比如要并行开发、
要单独出包）再拆，不为了模块好看先付一遍接口税。

**判断标准**：新增一个页面，只需新建 `feature/<name>/` 三件套 + `ui/<name>/` 一个 ViewModel，
再在 `NativeApp` 挂一个目的地，不需要改任何既有页面的代码。

## 三、阶段

### M1 · 数据层归位（已完成，2026-12-04）

**目标**：`:core:data` 成为唯一的取数与持久化实现，`app` 只剩组装和界面。

**结果**：`app/data` 从 30 个文件、6779 行降到 10 个文件；`Store` 从 964 行降到 440 行。
具体落地情况见本章末的「实际结果」。

任务：

1. `LitApi`、`DataService`、`JwAuth`、`CasSso`、`CasAutoAuth`、`CasSliderSolver`、`CardApi`、`XsfwService`、`ZhydService`、`BathService` 迁入 `:core:data`。
2. `Store` 拆成三个：
   - `PreferenceStore`（外观、页面顺序、卡片显隐、触感开关）
   - `SessionStore`（教务 cookie、校园卡 cookie）。**这一项顺带还技术债**：现在 cookie 是明文存
     SharedPreferences，迁移时改成 Keystore 加密，并在首次启动把已有明文值加密后删除原文。
   - `SnapshotStore`（已有，继续作为快照读写门面）
3. 仓库端口补齐：`GradesRepository` 之外，补 `ExamsRepository`、`ScheduleRepository`、`CardRepository`、`BathRepository`。
4. `ui` 包里的 `BathController` / `WebDavSyncController` / `EduAuthController` 全部迁出。
   命名已统一为 `*Controller`（2026-12-04，见 `docs/NAMING.md`）；下沉时按职责再分：纯网络与解析变 `*Service`
   进 `:core:data`，持有状态的留在 `app/data`。
5. **刷新请求收敛**（当前最影响体感的技术债）：冷启动是「逐月枚举 24 个学期 + 每学期一次 6 个月日历」，
   约 30+ 次串行请求。迁移 `DataService` 时一并改成：并发度受限的并行请求、按「当前学期优先」分级返回
   （先让首屏有数据，历史学期在后台补）、结果按学期落缓存，命中就不重复拉。

**验收**：

- `app/build.gradle.kts` 不再直接依赖 OkHttp / kotlinx-serialization（由 `core:data` 的 `api` 传递）。
- `app` 的 `data/` 目录清空。
- `:core:data` 单测覆盖解析器：成绩 HTML、课表 HTML、考试日历 JSON、校园卡首页、电费、洗浴，每个至少一组真实样本。
- 冷启动请求数从 30+ 次降到首屏所需的最小集合（当前学期 + 最近一次快照），历史学期后台补齐。
- cookie 在 SharedPreferences 里不再以明文出现（`adb shell run-as` 直接查不到原值）。
- 全量测试通过，除启动速度外 APK 行为无变化（这阶段不该有用户可见改动）。

**风险**：`CasAutoAuth` 与 `CasSliderSolver` 依赖 WebView 与手势，迁移时要保持 Activity 生命周期语义，不能简单搬成纯函数。做法是拆成「纯解析部分进 `core:data`」+「WebView 部分留在 `app` 的登录模块」。

**实际结果**

已完成：

| 项 | 结果 |
|---|---|
| 网络与服务层 | `net` / `jw` / `card` / `campus` / `sync` / `support` 六个子包，20 个文件迁入 |
| 平台能力解耦 | `JwAuth` 不再直接调 `CaptchaOcr`，改为注入 `CaptchaSolver`；ONNX 与模型 assets 留在 app |
| Store 拆分 | `PreferenceStore`（444 行）+ `SessionStore`（214 行）+ `Store`（440 行，只剩缓存） |
| cookie 加密 | Keystore AES-GCM，旧明文首次读取时就地迁移；Keystore 不可用时退回明文 |
| 刷新收敛 | 课表/成绩/学期列表并发；考试按学期并发，限流 6 |
| 测试迁移 | 12 个数据层测试随代码进 `core:data`，模块测试数 10 → 124 |

未在 M1 做（已挪到 M2，理由见下）：

- **`ui/*Controller` 迁出**：剩下这三个类（`BathController` 455 行、`WebDavSyncController` 333、
  `EduAuthController` 181；`CheckinController`、`CampusCardController` 已迁到 `app/data`）不是纯数据层，
  它们的职责是「拿着 `UiState` 编排状态」——和 `TaskViewModel` 拆分是同一件事。
  在 M1 硬搬只会把 `UiState` 一起拖进 `core:data`，M2 又要搬回来。
  （后续：M2 已完成这部分 —— `BathController` → `data/campus/`，
  `WebDavSyncController` → `data/dav/DavController`，`EduAuthController` → `data/edu/`。）
- **仓库端口补齐**：`ExamsRepository` / `ScheduleRepository` 等端口的形状取决于 M2 拆分后的
  ViewModel 需要什么。先定义再拆 ViewModel，等于先猜一遍需求。
- **分级返回**：首屏先给当前学期、历史学期后台补。这需要改动 `Snapshot` 的产出方式，
  和 M2 的状态层重构绑在一起更省事。

### M2 · 状态层拆分（大部分完成，2026-12-04）

**目标**：`TaskViewModel` 消失，换成每页一个 ViewModel，每个不超过 300 行。

**实际结果**：`TaskViewModel` 仍在（538 行，从 1773 降下来），但它现在只剩「跨页共享的
界面状态 + 生命周期动作」——教务、校园卡、电费、澡堂、查寝、外观、提醒、更新全部各有
Controller，每页也各有 ViewModel。**没有按验收第一条删掉它**，因为剩下这些确实是跨页的：
`overview` 排布、`gradeTerm`/`gradeQuery`、以及 `logout` / `fullLogout`
这类要同时动所有块的动作。硬拆只会把同一份状态复制到几个 ViewModel 里。

（`TaskViewModel` 后来又从 538 降到 463 行：`Route` 枚举与 `NavLayout` 那一套
导航状态随死系统一起删了 —— 标签选中项由 Mochi 自己的 state 管，二级页由
`MochiNavHost` 的字符串路由管，界面层从来没读过 `nav.visible`。）

原计划的第 1–5 条都做完了；第 6 条（刷新分级返回，首屏先用上次快照、历史学期后台补）
**没做**，仍是 `ARCHITECTURE.md` 技术债表里那条「无分页/增量」。

任务：

1. 引入 `AppContainer`（手写，不引 Hilt）：持有 `:core:data` 的仓库实例，在 `Application` 里创建一次。
2. 按页面拆 ViewModel：

   | ViewModel | 来源 |
   |---|---|
   | `OverviewViewModel` | `TaskViewModel` + `OverviewLogic` |
   | `ScheduleViewModel` | `TaskViewModel` 课表部分 |
   | `ExamViewModel` | `TaskViewModel` 考试部分 |
   | `GradesViewModel` | 已有，保持 |
   | `SettingsViewModel` | `TaskViewModel` 设置部分 |
   | `CardViewModel` / `BathViewModel` / `CheckinViewModel` | 对应 Controller |

3. 每页状态用单一 `data class`（`OverviewUiState`、`ScheduleUiState`…），由 Mapper 从领域模型映射，**不在 Composable 里做业务判断**。
4. 一次性事件（登录失效、刷新结果提示）走 `Channel` → `Flow`，不用 `StateFlow` 塞布尔位。
5. **承接 M1 挪过来的两件事**：
   - `ui/*Controller` 五件套随对应 ViewModel 一起迁进 `core:data`（或直接消失——它们的编排逻辑
     并进 ViewModel，只有真正的取数部分留成 Repository）。
   - 仓库端口按拆分后的实际需求定义：`ExamsRepository`、`ScheduleRepository`、`CardRepository`、
     `BathRepository`、`CheckinRepository`。先有调用方，再有端口，不猜。
6. **刷新分级返回**：`refresh()` 先产出「当前学期 + 上次快照」让首屏可用，历史学期的考试在
   同一个协程里继续补，补完再推一次。这是 M1 里唯一没做完的性能项。

**验收**：

- `TaskViewModel.kt` 删除，全项目无残留引用。❌ 未做，理由见上（只剩跨页状态，538 行）
- 每个 ViewModel ≤ 300 行，每个 `UiState` 是单一不可变 data class。✅
- 新增 `:app` 架构测试：`feature` 包里不允许出现 `com.luolit.app.data` 的 import。✅ `FeatureBoundaryTest`

**风险**：拆分过程中容易出现「两个 ViewModel 抢同一份状态」（比如刷新同时影响概览与课表）。解法是把刷新收敛到仓库层的单一 `refresh()`，各 ViewModel 订阅同一条数据流，而不是各自发请求。

**进度**（按「一次搬一块、每块单独提交、每次全量单测」推进）：

| 块 | 状态 | 落点 |
|---|---|---|
| `AppContainer` / `AppEvents` / `SessionGate` | 完成 | `app/data/`，`LitApplication` 创建一次 |
| 架构约束测试（feature 不许 import app.data） | 完成 | `app/src/test/.../FeatureBoundaryTest.kt` |
| 查寝 | 完成 | `data/checkin/CheckinController` + `ui/checkin/CheckinViewModel` |
| 手动考试 | 完成 | `data/exams/ExamController` + `ui/exams/ExamViewModel`（排序与落盘收在 Controller） |
| 校园卡 | 完成 | `data/campus/CardController`：余额、静默续签、充值下单。**界面入口 2026-12-04 才接通**，见 M5 第五轮 |
| 电费 | 完成 | `data/campus/PowerController`：读数、用量预测、充值（换票路径与卡不同，故独立）。界面入口同上 |
| 统一身份凭证 | 完成 | `data/campus/SsoController`：Keystore 凭证。**界面上原来没有**（2026-12-04 补）。**自动重登开关 2026-12-05 撤掉**：判据改为「本机有没有凭证」，见 M6 第四轮 |
| 教务凭证 | 完成 | `data/edu/EduAuthController`：`saveAndVerify`（存前先登一次验证密码）+ `autoLoginMissing` + `retryWithAuto`。界面与统一身份同一组（`auto-login`），2026-12-05 接通 |
| 跨域协调 | 完成 | `data/campus/CampusCoordinator`：绑定回调、模拟掉线、重登诊断、解绑 |
| 澡堂（`BathController` 455 行） | 完成 | `data/campus/BathController` + `model/BathUiState`：浴室列表、预约、退订、空位；续签复用 `CardController.fetchOrRenew` |
| WebDAV（`WebDavSyncController` 330 行） | 完成 | `data/dav/DavController` + `model/DavUiState`：配置、测试、上传、下载、导入、兜底。导入后的界面重读用 `onImported` / `onFallbackLoaded` 回调交给外壳（快照与登录阶段还在教务那块）；**暂不做独立 ViewModel**，等设置页搬过来由 `SettingsViewModel` 一起持有 |
| 设置 · 外观与称呼 | 完成 | `data/settings/AppearanceController` + `model/AppearanceUiState`：深浅模式、dock、动态取色、课表显示、触感、昵称（字号后来整条删除了，见文末）。`MainActivity` 改为读 `AppearanceViewModel` 的主题；顺带删掉 `UiStyle`（Neo 无渲染实现）与 `SeedPreset`（无消费者） |
| 设置 · 通知与更新检查 | 完成 | `data/settings/NotifyController` + `model/NotifyUiState`：课前/电费/查寝开关、保活探针与系统权限自检；探针换回会话后由容器回调重读校园卡与电费。`data/settings/UpdateController` + `model/UpdateUiState`：查 Gitee Releases 比版本。ViewModel 为 `ui/settings/SettingsViewModel` |
| 设置 · 页面本体（M6 第一轮） | 完成 | `feature/settings/` 三件套 + `ui/settings/SettingsViewModel`，账户/外观/提醒/网盘/关于/退出六组。七项无消费方的偏好**故意不放** |
| 教务数据（快照刷新 + 登录/退出 + phase） | 完成 | `data/edu/EduController`（571 行）+ `model/EduUiState`：恢复、刷新、登录结果、退出收尾、周次、网盘导入收尾；`EduAuthController` 同搬并改持自己的 `AutoLoginUiState` 流。**`TaskViewModel` 降为外壳（546 行）**：只剩导航排布、路由、toast、`loginRequest`、定时刷新调度与 `logout` / `fullLogout` 这类跨块生命周期动作，等 M3-M6 各页 ViewModel 建立后删除 |


### M3 · 考试页（已完成，2026-12-04）

**目标**：第二个完整页面，验证「列表 + 筛选 + 表单编辑」这套组合。

**实际结果**

| 项 | 落点 |
|---|---|
| 页面状态 | `feature/exams/ExamsUiState.kt`：`ExamsUiState` / `ExamTermUi` / `ExamItemUi` / `ExamDraft` |
| 合并与分组 | `feature/exams/ExamsMapper.kt`：`examsUiStateOf()` 走 `ManualExam.merge`，学期键统一 `TermCode.key` |
| 页面 | `feature/exams/ExamsScreen.kt`：`MochiLazyLargeTitleScaffold` + `MochiChipGroup` 筛选 + `MochiListSection` 分组 |
| 表单 | `MochiSheet` + `MochiListTextFieldRow`；**保存放在面板标题栏**，软键盘弹起时也点得到 |
| 删除 | `MochiListButton`（destructive）→ `MochiConfirmationDialog` |
| ViewModel | `ui/exams/ExamViewModel.kt`：合成「教务快照考次 + 手动记录 + 学期筛选」，学期选择留在 ViewModel |
| Controller | `data/exams/ExamController` 去掉学期筛选，只管手动这一份（`manual: StateFlow<List<Exam>>`） |
| 删除 | `model/ExamsUiState.kt`（页面状态已由 feature 切片接管） |

验收结果：

- 教务考试、手动考试、跨学期筛选、增删改全通（模拟器 + **真机**各走了一遍：
  添加 → 重启仍在 → 编辑 → 删除）。
- 手动考试存在独立文件，刷新与重启都不丢。
- 空学期显示 `MochiEmptyState`，不是空壳卡片。
- 单测新增 `ExamsMapperTest`（19 项），全项目 **418** 项全绿。
- 一个实现细节值得记：`TermCode.label` 只认 `202601` 与 `2026-2027-1`，分组键已被 `TermCode.key` 归一成
  `2026-2027-S1`，喂回去拿不到标签，所以标题在 Mapper 里自己按正则拼。

**真机补齐的三处（`f3d2176`）** —— 模拟器上全都看不出来：

1. 状态栏图标明暗必须跟应用 `ThemeMode` 走，不能跟系统深浅走。无参 `enableEdgeToEdge()`
   按系统深浅决定，系统深 + 应用浅会得到浅底白图标。改为自己设
   `isAppearanceLightStatusBars`，主题变化时用 `SideEffect` 跟随。
   注意重复调 `enableEdgeToEdge(statusBarStyle=…)` 改不动已设好的图标。
2. 表单里的学期胶囊要按时间倒序，**当前学期不能排到末尾**：真机一排四个刚好装不下，
   默认选中的那个滚出屏幕，看着像「一个都没选」。
3. 占位文字要带「例 」前缀。`2026-01-05` 当占位时，灰色与实填在真机上几乎分不出来，
   用户会直接点保存再被校验拦住，以为自己填过了。

### M4 · 课表页（已完成，2026-12-04）

**目标**：最难的一页，也是唯一需要自绘布局的页面。

**最终形态**：按天卡片 + 每天一条纵向时间轴，一套形态走天下。

**刻意没做的**：旧版还有一套 7 列时间比例网格（横屏 / 平板用）。要按分钟比例摆卡片、
处理自动缩放、避开刻度碰撞，成本是竖屏这套的四五倍，而手机横屏看课表不是主要场景。
取舍写在 `ScheduleUiState` 的 KDoc 里，不是漏做。

已完成：

- `feature/schedule/` 三件：`ScheduleUiState`（不可变状态）、`ScheduleMapper`（纯逻辑：周次选择、
  按天分组、进行中/已上完、课程色下标）、`ScheduleScreen`（Mochi 组件）。
- `ui/schedule/ScheduleViewModel`：`combine(edu.ui, clock)`。周次**不**存在这里 ——
  它是 `EduUiState.weekIndex`，概览页、下一节课提醒、桌面小组件读的是同一个值。
- 课程色借用 `CoursePalette`（`core:designsystem`，深浅两套），同一门课在任何一周都是同一色。
  这份色板**桌面小组件也用同一份** —— 以前两边各有一份，同一门课颜色不同。
- 竖向时间条用 `Modifier.height(IntrinsicSize.Min)` 跟住右侧卡片高度（旧界面踩过竖条超长）。
- 上午 / 下午之间插一条分隔线，按**节次**（第 5 节起）而不是按时间判定。

**真机验收**（2026-12-04，Redmi zorn / 1440×3200@600dpi，真实课表 18 周）：

- 第 13 周 10 节，周一 3 节、周五 1 节（今天，已上完的课压淡）、周六周日「没有课」。
- 周次下拉列出全部 18 周，带「节 · 门」与「本周」标记，选中行有勾。
- 切到第 18 周（无课）→ 空状态文案 + 「回到本周」；点它回到第 13 周。
- 深浅两套主题、系统字号 1.3 倍下均不溢出。
- 冷启动 599ms，无 FATAL / ANR。

**真机上才暴露的三个问题**（都属于「Mochi 的默认值与这一页的语义不匹配」）：

1. 周次下拉默认圆角 10000dp（全圆胶囊）。里面放的是**两行**字，全圆角会把它鼓成
   一只椭圆药丸，跟下方方正的日期卡片完全是两种语言。改 `buttonCornerRadius = 26.dp`
   与 `MochiListDefaults.sectionCorner` 对齐。
2. 下拉外面套 `MochiListSection` 时，两个形状的圆角对不上，四个角各漏一小块白色月牙。
   去掉外层白卡片，让边界只出现一次。
3. 「回到本周」用 `MochiListButton` 是固定胶囊形，和上面 26dp 的按钮摆一起像两套设计。
   改成 `MochiListSection + MochiListRow`（可点击行，副标题写「跳到第 N 周」）。

**仍缺的**（不在本里程碑）：课程详情弹层、学期进度条、横屏网格。

### M4.1 · 统一 UI 语言（已完成，2026-12-04）

**起因**：M4 做完后确认「已经做好的和未来的界面也都要用 Mochi」。审计结果：`src/main` 里
**已经零 Material import**，9 个含 `@Composable` 的文件全部用 Mochi —— 界面这一层本来就是干净的。
但翻出两个真实缺口，都在**桌面小组件**上：

1. **小组件是手写的第二套配色。** `colors_widget.xml` + `values-night/colors_widget.xml` 两份
   XML，只跟着**系统**深浅走。而应用允许独立选浅色 / 深色，于是「系统深色 + 应用浅色」时，
   桌面是黑卡片、点进去是白底 —— 看起来像两个 App。改一次品牌色还要改两处。
2. **同一门课在桌面和 App 里颜色不同。** 色号算法各写一遍（小组件 `%6+1`、课表页 `%1000`
   再对色板取模），而且**色板本身也是两份**（小组件深蓝/靛/深绿/棕/红/墨青，课表页
   紫/蓝/绿/黄/粉/青）。色号统一之后颜色仍然对不上，因为色板不同 —— 这一层只有把两条链路
   摆在一起比才看得出来。

完成：

- 删掉 `colors_widget.xml` 与 `values-night/colors_widget.xml`。新增 `WidgetColors`：
  深浅由 `PreferenceStore.themeMode` 决定，颜色从 `LitPalette.toMochiColorScheme()` 生成。
  卡片圆角从写死的 20dp 改成 26dp（与 `MochiListDefaults.sectionCorner` 同值）。
- 课程色号抽到 `core:model` 的 `CourseColor`（只依赖字符码，不用 `hashCode` ——
  小组件跑在另一个进程里，`hashCode` 不保证跨进程一致）。课表页与小组件都委托它。
- 课程色板抽到 `core:designsystem` 的 `CoursePalette`（深浅两套，两个消费者共用）。
- `AppearanceController` 切主题时调 `ScheduleWidgets.refresh()`。小组件的颜色是**渲染时**
  算的，不主动重画的话，桌面会一直停在旧配色上直到下次课表刷新。
- `MochiUiConventionTest` 守住这条约定：不许 import Material；声明了 `@Composable` 的文件
  必须用 Mochi（Glance 豁免，理由写进 `docs/NAMING.md` 第 9 节）。

**真机验收**（2026-12-04）：

- 应用切深色（系统仍浅色）→ 冷启动 → 桌面小组件跟着变深。这是本次改动的核心目标。
- 教学页与小组件色条逐像素比对：sRGB→Display P3 换算后**误差 ≤ 1**（截图走 P3 输出，
  所以实测值比色板原值偏红，是色彩空间转换而非代码问题）。六组全部吻合。
- 无 FATAL / ANR / 小组件加载失败。

**修补（2026-12-04 晚）：「跟随系统」下小组件不变深**

用户报「开启暗色后小组件不变黑」。实测：显式选「深色」正常，只有 `跟随系统`
+ 系统深色时桌面卡片是白的。根因是小组件**自己**读
`applicationContext.resources.configuration.uiMode` 判断系统深浅 —— 它在后台
渲染路径上读到旧值。修法是把判断权交回界面：`AppearanceController` 每次确定深浅
就写 `PreferenceStore.resolvedDark`，小组件只做一个 `== "dark"` 的判断。
`resolvedDarkOrNull` 保留「界面还没写过」这一态，那种情况小组件才自己兜底。
`ResolvedDarkTest` 守住写入格式与三种读取结果。

### M5 · 概览页（已完成，2026-12-04）

**目标**：首页，六张卡片的编排与实时状态。

任务：

- 课程状态条（正在上课 / 下一节 / FREE）、今日时间轴、考试倒计时、校园卡余额、学期进度、学业概况。
- 卡片排序与显隐：设置里的配置存进 `PreferenceStore`，隐藏的卡保留原位置。
- 校园卡、电费、洗浴、查寝四个模块接入（对应 M1 迁好的仓库）。
- 登录失效时进「只读浏览」，不清空数据、不挡登录门。

**验收**：

- 六张卡全部可用，排序与显隐改完立刻生效。
- 断网、未登录、登录失效三种状态各有明确提示，不白屏。
- 下拉刷新等真实请求结束（沿用成绩页的 `snapshotFlow` 桥接方式）。

完成：

- 概览的纯逻辑（`OverviewLogic` / `OverviewLayout` / `NextClassHint` / `TimelineTouch`，
  约 900 行）从 `ui` 整体搬到 `feature/overview`。**不搬不行**：`OverviewScreen` 要进
  `feature`，而 `feature` 反向 import `ui` 会形成包循环（`FeatureBoundaryTest` 守这一条）。
- 新增三件套：`OverviewUiState`（八种卡的 payload）、`OverviewMapper`（纯逻辑，
  时间全部走参数）、`OverviewScreen`（无状态）。
- **「哪张卡有内容」收进 mapper**，页面只有一句 `cards.forEach`。用户开着「校园卡」
  但没绑卡时，首页不该摆一张写着「绑定后可见」的空壳 —— 绑定入口在设置里。
- 「周几」文案原先三个 mapper 各抄一份、下标口径还不统一（有的 0 起、有的 1 起），
  统一到 `core:model/DateLabels.kt`，导出 `weekdayLabel`（0 起）与 `weekdayLabelOfIso`（1 起）。

**只有真机/模拟器才暴露的三个问题**（都已修）：

1. **全新安装时首页写着「今天没有课」**。原因是课程状态卡无条件渲染，而
   `headlineOf(emptyList())` 的兜底文案是「今天没有课」。把「没读到数据」说成
   「没有课」是这个页面最容易骗到人的一句话 —— 早上看到就不去上课了。改成没有快照
   时不画这张卡，由页面空态说明是「还没登录」还是「还没刷新」。
2. **概览卡片点了没反应**。`BathCard` 外发 `"bath"`，但新界面只有五个一级标签，
   `fromRoute` 查不到就静默返回 null。改成 `OverviewTarget` 枚举（编译期拦住拼错），
   澡堂卡暂时**不接点击** —— 「能点但点了不动」比不给点更伤人。
3. **连点同一张卡第二次不动**。`setRouteHint` 只写 hint 不切页，靠
   `LaunchedEffect(routeHint)` 触发；值没变就不会重启。跳完立刻 `consumeRouteHint()`，
   下一次点击是 null → 值，照样能触发。

另外两处手感修正：学期进度的柱子点击区原先只有柱子本身（最矮约 8dp，点不中），
改成整列可点；深色下状态胶囊的 13% 底色与背景同色，按深浅分开给（深色 22%）。

**第二轮真机复验（`9b45d17` / `d97f632`）** —— 这次挖到一个真正的数据 bug：

1. **`cardEverBound` 读不回历史的 `"on"`**（严重）。重构拆 `Store` 时这一项从
   `putString("on"/"off")` 被误改成 `putLong(1L/0L)`，而读的一端还在用 `num()`，
   `as? Number` 对 `"on"` 拿到 null → **恒为 false**。后果不是显示错，是判定错：
   `EduController.refresh` 里 `cardExpected = … || cardEverBound` 恒假，整块校园卡
   被排除在成败判定之外，教务那一半的成功把「统一身份已过期」盖成了对勾。
   真机现场：日志 `refreshCard -> not bound` + `fetchPower skip`，界面「✓ 已更新」。
   修法是双向兼容（读取认 String/Number/Boolean，写入回 `"on"/"off"`）——只改回读
   `"on"` 会把已被 bug 写成 `1L` 的机器反过来判死。这是全仓唯一一处被改成数字的开关。
   教训：**拆 Store 这类「纯搬运」的重构最容易改错类型，而它不会编译失败**。

2. **刷新提示会常驻，还会说错话**。原先列表顶部是 `refreshNotice ?: error` 兜底，
   `error` 会一直留着直到下次刷新成功，于是课表已经是新的、顶上还写「刷新失败」；
   而校园卡过期这件事，余额卡里那行红字就在数字底下写着，再说一遍是噪音。
   现在概览页只认瞬时的 `refreshNotice`，`error` 字段整个删掉（留着就会再被误用）。

3. **新增 `RefreshMark.Partial`**。「教务成功 + 统一身份过期」这一档原先无处可去，
   报 `Ok` 会让用户以为余额也是新的，报 `Warn` 又把他刚刷到的课表说成失败。

4. **提示条文案不再由页面判断**。`RefreshNotice` 增加 `title`：同一种语气下标题
   不一定一样（「一个账户都没登录」vs「只成功一半」），页面判不出来 —— 那要知道
   jw 与 card 各自的授权结果，是业务知识。

5. 两处文案修正：`nextHint` 课名前置（原先「周一 12月7日 10:00 · 算法设计与分…」
   被截断）；`staleOf` 跨天带日期（凌晨看到「上次读到 3:15」分不清哪天）。

**第三轮：设置入口与预测性返回** —— 起因是「概览页右上角的刷新按钮没用了，设置放那里」。

1. **设置从第五个标签改成推入页**。底部标签五改四：标签是高频目的地，设置是低频页，
   占一个常驻位不划算，腾出来让四个标签每个都更宽、更好点。设置改成
   `MochiNavHost` 里推入的一页，根路由是标签页。
2. **四个一级页面右上角统一放设置**（`core:designsystem` 的 `LitSettingsButton`）。
   只放概览页不够：用户在课表页想改外观还得先回概览。抽到 designsystem 而不是各写
   一份，是为了同一个齿轮、同一句读屏文案、同一个 `contentKey`。
3. **刷新按钮全部撤掉**（概览 / 课表 / 考试 / 成绩）。这四页都已经有下拉刷新，
   右上角再放一个刷新是重复入口。考试页的加号是该页独有操作，保留。
4. **用 `MochiNavHost` 替掉手写的 `Box` 叠加**，为了拿到内建的预测性返回：
   推入页跟手缩小、圆角与来源页配对、松手才决定退不退。手写 `BackHandler` 只能
   「按下即返回」，中间那段跟手过程完全没有。
5. **`android:enableOnBackInvokedCallback="true"`**。此前**没开**，所以预测性返回
   根本不生效 —— 这是容易被忽略的一步：代码写对了，manifest 没开等于没做。

真机（`240705da`）验证：四个标签页右上角都是齿轮、都能推进设置页；设置页只有一层
标题栏、底部栏隐藏；系统返回键 / 右滑手势 / 左上返回按钮三条路径都能回到来源页，
右滑中途截图能看到设置页缩小 + 圆角 + 右移，左侧露出来源页。测试 524 项全绿。

**测试**：新增 `OverviewMapperTest` 55 项（八种卡的进入条件、排布应用、两个展开分支、
跨零点剩余时间）与 `SessionStoreTest` 5 项（`cardEverBound` 的 on/数字双向兼容），
全量 524 项通过。真机 `240705da` 复验：提示 2 秒内是「更新了一部分 / 统一身份登录
已失效」，6 秒后收起干净，余额卡红字仍在。

**第四轮：统一身份原来根本没有入口（2026-12-04 补）**

用户报「账号不能登录」。查下来是两个独立故障叠在一起，都表现为「点了没反应」：

1. **教务「重新登录」接错了计数器**。`loginRequest` 曾有两份：外壳 `TaskViewModel` 的
   与 `GradesViewModel` 的。设置页注的是外壳那份，而 `MainActivity` 只
   `LaunchedEffect` 监听 `gradesVm.loginRequest` —— 数字加在了没人看的地方。
   从成绩页点能弹登录页、从设置页点毫无反应，两边都不报错。修法是把接线改成
   `gradesVm::requestLogin`，并**删掉外壳那份死字段**（留着迟早再被误注一次）。
   `ReadOnlySessionTest` 里原本守护那个死字段的断言也一并改成守护真实契约。

2. **`CardLoginActivity` 全代码库没有启动点**。它只声明在 manifest 里，没有一处
   `startActivity`；`CampusCoordinator.onCookie()` 同样没有调用方。于是
   `xsfwCookie` 永远为空，余额卡的红字「登录已失效」永远消不掉。修法：
   - `AccountUi` 增 `cardExpired`（有旧数字但会话已失效），与「从没绑过」分开说；
   - 「统一身份」行从 `Info` 改成 `Action`，点击走新增的 `SettingsActions.bindCard()`；
   - `OverviewTarget.Card` 让余额卡可点，**直接落 `setting/account`** 而不是设置首页
     （让用户再找一层就是又一次「点了没反应」）；
   - `NativeApp` 增 `normalizeHint()`：三个来源写法不一（`settings` / `setting` /
     `setting/account`），不归一的话旧的 `setting` 会被当成标签路由静默跳不动。

顺带去掉一个打扰：`CardController.refresh()` 的「未绑卡」分支原先调 `requestBind()`。
计数器一旦接上界面，**概览页每下拉一次就弹出统一身份登录页**。现在只记日志返回 ——
绑定是用户主动动作。

真机（`240705da`）验证：点余额卡 → 账户页，统一身份显示「已失效」+「已失效，重新绑定后
余额与电费才会更新」；点该行 → `CardLoginActivity` 拉起学校统一身份认证表单；
点「取消」回账户页，状态不变（旧数字没被清掉）；返回概览下拉刷新**不再弹登录页**。

**第五轮：充值链路原来只接通了两层（2026-12-04 补）**

上一轮修的是「统一身份绑不上」，这一轮是同一类病的另一半：**校园卡与电费的充值
「做完了」但其实用不了**。

盘点时按代码实际状态逐项 grep，发现这条链路分三层：

| 层 | 状态 |
|---|---|
| Controller 下单（`CardController.recharge` / `PowerController.recharge`） | 早就写完 |
| 状态里写 `payUrl` + `payRequest` 计数器 | 早就写完 |
| `payRequest` 有人消费 → 拉起 `CardPayWebActivity` | **空的** |

`CardPayWebActivity` 代码 375 行齐全、`EXTRA_PAY_URL` / `RESULT_OK` 都在、
manifest 第 52 行注册得好好的 —— 全库**零 `startActivity`**。同时
`TaskViewModel` 里 `rechargeCard` / `rechargePower` / `onCardPayReturned` /
`onPowerPayReturned` / `consumeCardPayRequest` / `consumePowerPayRequest` 六个方法
全部零调用。这和 `CardLoginActivity` 是**同一个坑踩第二次**：声明了页面就等于欠一个
启动点，否则它只是个躺在 manifest 里的类。

修法：

1. **事件走 `AppEvents.OpenPay(url, tag)`**，不复用 `OpenWeb`。两者落地 Activity
   不同（一个 `CheckinWebActivity`、一个 `CardPayWebActivity`），混用还得在消费端
   按 tag 再分一次流，不如发射时就分清。
2. `MainActivity` 加 `payLauncher`，回来时**两边都刷**：用户在支付页可能付了也可能
   没付，只有刷一次才知道，而且「充完回来余额还是旧的」是最容易让人以为没充上的。
3. 两处充值**共用一个弹层**（`feature/overview/LitRechargeSheet`）。后端是两套
   （农行下单 vs 智慧用电支付页），但对用户是同一个动作。差异只落在三个参数：
   快选档位、金额规则（整数 / 两位小数）、是否要选房间。各写一份迟早出现
   「校园卡有 200 没有 300、电费能填小数但校园卡不能」这种没有理由的不一致。
4. 金额档位与格式规则抽到 `core:designsystem/money/LitRechargeAmounts`，由
   `LitRechargeAmountsTest`（11 项）守：全角数字折半角、前导零、全零不算有效金额、
   半成品（`"1."`）不报错但也不放行。
5. **充值按钮放在金额行右端**，不放卡底。它是「对这个数字做的事」；放卡底会被当成
   整卡动作的一部分，而余额卡整卡点击是跳设置页。会话失效时按钮不显示
   （`canRecharge = card.canRecharge && card.error == null`）—— 点了只会弹
   「请重新登录」，那等于在错误的地方放一个假按钮。

**为什么不把金额放进状态流**：正在输入的数字属于「这次弹层」。存进 `StateFlow`
会让每次按键往上游推一次重组；更麻烦的是关掉再打开会残留上次的金额 ——
上次充了 500，这次打开预填 500，手一滑就多充了。用 `remember(state.target)`
持有，关掉即弃。

真机（`240705da`）验证：
- 概览页两张卡的金额行右端都有「充值」按钮（坐标为 `[1137,1289]` / `[1137,1945]`）；
- 校园卡弹层：五档 50/100/200/300/500，默认选中 100，副标题说明「只收整数」；
- 点「去支付」→ 拉起 `CardPayWebActivity`，标题「校园卡充值 · 农行掌银」，
  农行 H5 支付页加载完成，系统弹「洛理Lite 想要打开 中国农业银行」；
- 电费弹层：五档 10/20/50/100/200，默认 20；只有一个房间时**不显示房间列表**
  但已自动选中（`rooms.singleOrNull()?.id`）—— 让用户为唯一选项再点一次是白费一步；
  点「去支付」→ 标题「寝室电费充值」，页面显示商户「洛阳理工学院」、金额 20.00；
- 返回后回 `MainActivity`、进程未重启（PID 未变）、零 `FATAL EXCEPTION`；
- 深色主题下弹层文字为浅色、选中态（浅蓝底深字）与未选中态区分清晰。

**测试**：新增 `LitRechargeAmountsTest` 11 项、`EventConsumerTest` 2 项
（「支付事件拉起支付页」检查 `is AppEvent.OpenPay ->` 与 `CardPayWebActivity::class.java`、
`onPayReturned()`；「校园卡与电费都会发支付事件」检查两个 Controller 都 `emit`）。
全量 663 项通过。

### M6 · 设置页（已完成，2026-12-04）

**目标**：把散在旧界面的所有偏好收进来，并清掉最后一批旧模型。

#### 第一轮：能立刻生效的部分（已完成）

`feature/settings/`（`SettingsUiState` + `SettingsMapper` + `SettingsScreen`）+ `ui/settings/SettingsViewModel`，
全部接现成 controller，`feature` 层不 import `app.data`。

**二级菜单**：一级页（`SettingsHomeScreen`）只列五个分组入口，每组右侧带一句现状摘要
（账户「已登录」+「统一身份未登录，余额与电费是旧数据」、外观「跟随系统」、提醒「开了 2 项」、
网盘「未配置」、关于版本号）。点进去是 `SettingsPageScreen`，每个分组是导航栈里独立的一页
（`setting/account` 这种路由），所以预测性返回、右滑手势、返回键对二级页一样有效。
原先六组一屏平铺二十多行，找「改深浅」要滚两屏。

| 组 | 内容 |
|---|---|
| 账户 | 姓名·学号（只读）、教务账户、统一身份（**两个账户分开列，且可点去绑定**）、上次读到数据、重新登录 |
| 外观 | 深浅模式（浅/深/跟随系统）、跟随壁纸取色、概览称呼、昵称（未设置时才出现） |
| 提醒 | 课前提醒、低电费提醒、晚间查寝提醒、统一身份后台保活、立刻检查一次会话；底部按缺失的系统权限逐条说明 |
| 网盘同步 | 服务器与账号、测试连接、自动上传、刷新失败时兜底、立即上传、从网盘取回 |
| 关于 | 检查更新（读 `PackageManager` 版本号）、洛理Lite |
| 退出 | 退出登录（留缓存）、完全退出（清空，二次确认写明不可撤销） |

两个账户**必须分开列**：教务与统一身份各自独立过期，合成一句「已登录」会掩盖
「余额是三天前的」——这是本项目踩过最多次的状态坑。

**统一身份这一行必须点得动**（2026-12-04 补）：余额卡一直红着「登录已失效」，
根因不是刷新逻辑，而是**没有任何入口能打开 `CardLoginActivity`** —— 它只声明在
manifest 里，全代码库没有一处 `startActivity`，`CampusCoordinator.onCookie()` 也没有调用方。
于是 `xsfwCookie` 永远为空，用户点遍应用也治不好。现在四个入口都能到达它：

| 入口 | 路径 |
|---|---|
| 设置 → 账户 → 统一身份 | `SettingsRowUi.Action` → `SettingsActions.bindCard()` |
| 概览余额卡 | 点卡片 → `OverviewTarget.Card` → 直接落 `setting/account` |
| 概览下拉刷新 | **不再**弹登录页（见下） |
| 余额卡 busy 角标 | 只是指示器，不可点 |

顺带修掉一个打扰：`CardController.refresh()` 在「未绑卡」分支里原本调了 `requestBind()`，
本意是「没绑就去绑」。一旦这个计数器接上界面，概览页**每下拉一次就会弹出统一身份登录页**。
现在改成只记日志直接返回 —— 绑定是用户主动动作，不该由刷新触发。

**七项「假开关」已全部删除**（2026-12-04）：`dockStyle` / `scheduleViewMode` / `hideEmptyWeekend` /
`scheduleDays` / `amoled` / `haptics` 加上更早的 `fontScale`，在新界面的消费点均为 0 处，
拨了不生效。按「没有消费方的偏好不许做成开关」的约定，连偏好键、同步字段、控制器 setter、
ViewModel 转发一起删干净 —— 留着只会让下一个人以为「功能已实现、只差接线」。
`SettingsMapperTest` 里有一条测试守着这些 key 不许回到设置页。

#### 第二轮：已做与未做

已做：

- 分组：账户、外观、提醒、网盘、关于、退出，五个分组页。
- 外观改用 Mochi 的 `PaletteStyle` + 种子色预设，**`UiStyle`（含 `Neo`）与 `SeedPreset` 已删除**
  （`grep UiStyle` 为空）。

**已按约定删除**：

- **字号三档**：`FontScale`（标准 / 大 / 特大）从来没有渲染消费方 —— `LitTheme` 只接
  `darkTheme` / `dynamicColor`。按「没有消费方的偏好不许做成开关」的约定，2026-12-04
  把枚举、`PreferenceStore.fontScale` 偏好键、`SyncPrefs.fontScale` 同步字段、控制器与
  ViewModel 的 `setFontScale` 一起删了。**字号现在跟系统走**，用户要调大就用系统的
  「字体大小」——那才是真正被所有界面尊重的那个开关。
- **另外六项一次清完**：`dockStyle` / `amoled` / `haptics` / `scheduleViewMode` /
  `scheduleDays` / `hideEmptyWeekend` 同样只有读写、没有消费方。这次连同
  `AppearanceUiState` 的对应字段、`DockStyle` 枚举、`PreferenceStore` 的键与访问器、
  `SyncPrefs` 的对应字段、六个 setter 全部删掉。旧设备上残留的键**不主动清**
  （读不到就没人读，主动 `remove` 反而让回滚到旧版本的用户丢设置）；老同步包里的这些
  字段由 `ignoreUnknownKeys` 跳过，有测试守着
  （`DavStoreTest.旧包里的已删偏好字段不会让解析失败`）。

**已删除的死系统**：

- **`NavLayout` 那一整套**：`Route` 枚举、`NavLayout` 模型与解析、`navOrder` / `navHidden`
  偏好键、`TaskViewModel` 里的 `moveRoute` / `setRouteVisible` / `setRoute` / `resetNav`，
  以及 `NavLayoutTest`。原因不是「编辑入口没做」，而是**界面层从来没读过它**：
  标签选中项由 Mochi 自己的 state 管，二级页由 `MochiNavHost` 的字符串路由管。
  `OverviewLayout` 是相反的例子 —— 它被 `MainActivity` 传给概览页，**真的在用**，
  所以保留，缺的只是编辑入口。

**没做（留着，别以为已经能用）**：

- **概览卡片顺序与显隐**：`OverviewLayout` 渲染端通着（概览页真的按它排卡片），
  但设置页里的编辑入口没有。这是唯一还欠接线的一项。

**验收**：

- 旧外观枚举彻底删除，`grep UiStyle` 为空。✅
- 换主题后重启，设置保留。✅
- 帮助文档：已按决定**去掉这个功能**，`docs/HELP.md` 与 README 里的相关条目一并删除。
  没做的功能不留在路线图里当待办。

#### 第三轮：自动重登开关接上界面（2026-12-04 补）

**先记一次判断失误，免得下次又照错的结论干活。**

盘点技术债时我报过「`ssoAutoLoginOn` 在生产代码里只被写成 `false`，自动重登
子系统（`CasAutoAuth` 746 行 + `CasSliderSolver` 269 行）永远不执行」。这句**错了一半**，
错在只 grep 了 `SsoController.setAutoLogin` 与 `TaskViewModel.saveSsoAuto`，
**没查 `LoginActivity` 里的 JS 桥**：

```kotlin
// LoginActivity:276 / :298 —— 登录页注入的脚本自己会存
if (u && p && u.value && p.value) LuolitBridge.saveFormCredentials('sso', u.value, p.value);
```

登录页有一条「记住账号密码（仅加密存本机，不上传）」勾选框，**默认勾选**
（`rememberEnabled = true`），`saveFormCredentials` 按 `scopeName` 分写到
`Scope.Sso` / `Scope.Edu`。所以凭证在用户正常登录时就已经存下来了 ——
真机 `shared_prefs/litkb-secret.xml` 里两条都在、都是密文，早于本次改动就存在。

教训：**「某个 setter 零调用」不等于「这个能力不存在」**。同一个能力可能有第二条
写入路径（这里是 WebView 的 JS 桥，不在 Kotlin 调用图里）。判断「有没有消费方」时
要把 `@JavascriptInterface` 和反射这类跨语言入口一起算上。

**那这一轮真正缺的是什么**：不是凭证保存（登录页有），也不是自动重登逻辑（写完了），
而是**设置页没有任何地方能看见、能改这两件事** —— 存没存过、自动重登开没开，
界面上一个字都没有。`UI_BRIEF.md` 第 90 行早就写了「自动重登开关 + 凭证保存」，
但设置页只有三行只读状态。

补的东西：

| 行 | 类型 | 说明 |
|---|---|---|
| 统一身份凭证 | `Action` | 有凭证显示「已保存」，没有则「未保存」；点开弹层填学号密码 |
| 掉线自动重登 | `Toggle` | **没凭证时置灰**（`onChange = null`）—— 拨了只会弹「请先保存」，必然失败的位置不该放能点的开关 |
| 清除统一身份凭证 | `Action` | 只在有凭证时出现，连带关掉自动重登 |

凭证弹层的两条约定：
- 密码框 `secure = true`，**明文永不上屏**（截图带不走）；
- 账号密码只存这次弹层（`remember`），关掉即弃，不进 `StateFlow` —— 与充值金额同一套理由。

`combine` 有 5 条流的上限，加 `sso.ui` 后变成六路，把 `edu` / `card` / `sso`
先并成 `Triple` 再进外层，不用 vararg 版本（那个会丢类型）。

真机（`240705da`）验证：
- 账户页出现「保存统一身份凭证 · 未保存」与置灰的「掉线自动重登」（副标题「先保存凭证才能开启」）；
- 点开弹层 → 学号 / 密码两格 + 「存在本机，用 Android Keystore 加密，不上传、不同步到网盘」；
- 保存后行变「已保存」、开关可拨、出现「清除统一身份凭证」；
- 开关注入 `ssoAutoLoginOn` 双向可控：点一次写 `off`，再点写 `on`；
- `litkb-secret.xml` 里 `credentials.sso` 为密文，`grep` 明文密码与学号均为 0 命中；
- 手动探针（「立刻检查一次会话」）跑通：`source=manual card=ok zhyd=ok xsfw=ok tgc=true`。

**测试**：`SettingsMapperTest` 新增 3 条 —— 没凭证时开关不能拨、有凭证才能拨且出现清除入口、
被动态码挡住时副标题必须说出原因（「开着但没起作用」是最骗人的状态）。全量 666 项通过。

#### 第四轮：教务凭证接上界面，然后**把开关整个撤掉**（2026-12-05）

起因是一个追问：「教务账户会自动登录吗」。查下来答案有点尴尬。

**教务一直会自动重登，而且关不掉。** 三个触发点（`EduController:133` 冷启动、
`:198` 刷新前、`:383` 刷新时被服务端判掉）都是「存过凭证就重登」，判定写的是
`secrets.has(Scope.Edu)` —— 没有开关。而它的保存/关闭方法（`EduAuthController.saveAuto`
/ `saveLocalOnly` / `disableAuto`）**全仓零调用**，只到 `TaskViewModel` 就断了，
`eduAuth.ui` 也没有任何订阅者。于是用户唯一的关法是回登录页取消那个默认勾选的
「记住账号密码」，而没人会想到去那里找。

这和第三轮统一身份的病因一模一样（同一个人的两套账号，连没做完的方式都对称）。

**补的东西**（与统一身份同一组，`auto-login`）：

| 行 | 说明 |
|---|---|
| 教务凭证 | `Action`，已保存 / 未保存；点开弹层填学号密码 |
| 清除教务凭证 | 只在有凭证时出现 |

教务与统一身份的实质差别，写进了 `EduAuthController.saveAndVerify`：**存之前先登一次**。
教务是图片验证码，本地 OCR 能跑完，所以密码错了当场就报在弹层里；统一身份的 CAS
只能存着等下次用。同理，两个凭证是**两张弹层、两个 `Scope`**，合成一张会让人以为
填一次两个都存上了。

**然后做了一件更彻底的事：把两个自动重登开关全部删掉。**

原先的设计是「用户显式同意才自动重登」，做成一个默认 `off` 的开关。实际效果是：
用户存了凭证、界面摆着开关、自动重登一次都不跑 —— 而「隔天必须重新输密码」这个洞
只有用户自己撞上才看得见。**默认关着的开关等于没做这个开关**，还把用户真正在乎的
那句话（「它到底会不会自己登回来」）藏进了一个需要学习的控件里。

新判据只有一条：

```kotlin
// CasAutoAuth.canAttempt
if (!store.session.secrets.has(SecretStore.Scope.Sso)) return false
if (store.preference.ssoAutoBlockedReason.isNotBlank()) return false   // 熔断
if (lastFail > 0 && now - lastFail < FAIL_COOLDOWN_MS) return false     // 冷却
```

**存密码这个动作本身就是同意。** `eduAutoLoginOn` / `ssoAutoLoginOn` 两个字段连同
它们的 `KEY_*` 一起从 `PreferenceStore` 删掉了（只留在 `resetSessionScoped()` 的清理
清单里，因为旧版本可能写过盘）。设置页那两行 `Toggle` 也没了，组里只剩「凭证 / 清除」
两行 + 一句 footer 说明当前谁会自己登回来。

**为什么动态码不做成弹窗让人填**（这一条被问过，明确记下来）：

`CasAutoAuth` 有 5 个调用点在**后台**：`KeepAliveProbeJob` 三处（每 15 分钟）、
`CheckinReminderReceiver`（晚间）、`PowerController` 的定时刷新。这些上下文里没有
Activity，Android 12+ 又禁止后台启动 Activity（`BAL` 限制），所以那条路上根本没有
「弹窗」这个能力。就算弹出去了，动态码来自企业微信、两分钟失效，半夜的框到用户早上
看见时码早废了。

所以现在的分工是：**后台撞到动态码就熔断停手并记下原因**（`ssoAutoBlockedReason`），
设置页那一行副标题改成「被动态码挡住，需手动登一次」、footer 说明怎么恢复。
「让用户填码」是前台的活，将来要做的话放在用户正看着屏幕的时候，而不是想办法塞进
后台任务里。

真机（`240705da`）验证：
- 账户页两个组：「账户」（我是谁 + 两个账户活着吗 + 重新登录）、「自动登录」（四行凭证）；
- `uiautomator dump` 里 `checkable="true"` **为 0** —— 整页已无开关控件；
- footer 随状态变：两个都存了说「两个账户掉线时都会自己登回来，平时不打扰」；
- 副标题全部单行，不再折行。

**顺带修的一处**：两套凭证原先混在「账户」组里，把「教务还活着 / 统一身份已失效」
这两行状态隔开了六行配置，扫一眼看不出余额是旧的。拆成独立的「自动登录」组之后，
账户组只剩四行状态。

**测试**：`SettingsMapperTest` 改写/新增 6 条（含一条「副标题不超过一行」的守卫，
上限 14 字，只作用于 account / auto-login 两组 —— 别的组的说明性长句折行是有意的）；
`CasSliderSolverTest` 新增「有凭证就能自动重登，不需要开关」。全量通过。

### M7 · 周边能力（大部分已完成，2026-12-04）

| 项 | 内容 | 状态 |
|---|---|---|
| 桌面小组件 | 已重写为 Glance：紧凑/单栏/双栏三档、今天无课自动显示下次课程 | 已完成 |
| 澡堂详情页 | 浴室列表 / 选时段 / 空位 / 下单 / 用水码 / 退订 / 历史 | 已完成 |
| 查寝详情页 | 今日状态 / 定位距离 / 一键签到 / 扫码签到转官方页 | 已完成 |
| 液态玻璃 | `mochiGlassMaterials` 接进 `LitTheme`，底部标签栏半透明，不给开关 | 已完成 |
| 更新检查 | Gitee Releases 取 tag 最大版本，迁进 `:core:data/support/` | 已完成 |
| WebDAV 同步 | 全量备份与取回，凭据不落明文 | 已完成 |
| 上课提醒 | 基于课表快照的本地通知，可设提前量 | 已完成（`data/settings/NotifyController`） |
| 定时刷新（教务 / 校园卡） | `AutoRefreshScheduler` 在跑，但 `enabled` 没有任何界面能拨开 | **回归，见 `DEFECTS.md` D1** |
| 诊断页 | 日志导出、缓存清理、快照重算 | **未做**（定位靠 `AuthLog` + adb 读日志，见 `DEFECTS.md` D8） |

**这一轮踩过的三个坑，写在这里免得重犯：**

1. **`AppEvents` 有过一次「只发不收」。** 十几个 `events.toast(...)` 全部被静默丢弃，
   `OpenWeb` 更让「打开官方查寝页」点了毫无反应。现在 `EventConsumerTest` 守着：
   源码里有人 `emit`，就必须在 `MainActivity` 找到 `collect`。
2. **新页面会「做完了但进不去」。** 澡堂卡要 `activeOrder != null`、查寝卡要
   `bound && loaded`，可用户恰恰没订单、没绑定时才最需要进去。现在设置页有
   「校园生活」组做兜底入口，`PushedPageEntryTest` 守着路由分支与 `refresh()` 调用。

   **这个坑后来又踩了两次，都不是「新页面」而是「老页面从没接过」。**
   `CardLoginActivity` 声明在 manifest 里却没有一处 `startActivity`，于是统一身份
   永远绑不上；`CardPayWebActivity` 同理，于是充值下单成功却永远到不了支付页。
   两者都是「代码齐全、manifest 齐全、点了没反应、不报错不崩溃」。现在的规矩：
   **声明一个 Activity 就等于欠一个启动点**，新页面上线前先
   `grep -rn "SomeActivity::class" app/src` 确认有入口。
3. **接口字段看着像人话，其实不是。** 澡堂的 `sex` 是 `"0"`/`"1"`，
   界面上没法自查。换算成男女标上去以后，有人照着「开元校区第二浴池 · 女」
   去找男浴 —— 而那间名字里根本没写性别。**结论：这种属性整个不上界面**，
   不管我们自认为换算得多对。

### M8 · 收尾

- ~~删除 `debug/NativeUiActivity` 与全部占位页~~：占位页（`NativeMigrationPlaceholder.kt`）
  已于 2026-12-04 删除；`debug/NativeUiActivity` 仍在，它是有用的调试入口，留着。
- 无障碍：TalkBack 标签、48dp 最小点击区、大字号不截断。
- 性能：冷启动到首屏可交互、列表滚动掉帧检查、图标预加载是否还需要。
- 补关键路径的仪器测试（Compose UI Test）：标签切换、搜索过滤、下拉刷新、主题切换。
  这几条现在只能靠真机目测，是回归风险最高的地方。
- 基线配置（Baseline Profile）与 release 混淆规则。
- 版本号与 tag 对齐，发版。

## 四、功能覆盖矩阵

| 功能 | 现状 | 目标阶段 |
|---|---|---|
| 成绩汇总 / 学期筛选 / 搜索 | 已迁 | 完成 |
| 考试列表 / 手动考试 | 已迁 | 完成 |
| 周课表 / 周次切换 / 课程详情 | 已迁 | 完成 |
| 今日时间轴 / 课程状态 / 考试倒计时 | 已迁 | 完成 |
| 学期进度 | 已迁（概览卡 + 点周跳转） | 完成 |
| 校园卡余额与绑定 | 已迁（概览卡） | 完成 |
| 电费 / 洗浴 / 查寝 | 已迁（概览卡 + 详情页） | 完成 |
| ~~页面顺序与显隐~~ | ~~旧界面~~ | 已按决定删除（标签固定四项） |
| 概览卡片编排 | 模型 + 存储通，**界面零入口** | `DEFECTS.md` D2 |
| 外观 / 触感 | 旧界面 | 外观已做；触感无消费方，偏好与开关一起删了 |
| WebDAV 同步 | 旧界面 | M7 |
| 桌面小组件 | 已用 Glance 重写，与主界面同源 | 已完成 |
| 上课提醒 | 旧实现 | M7 |
| 更新检查 | 旧实现 | M7 |
| ~~帮助文档~~ | ~~旧界面~~ | 功能已删除（含 `docs/HELP.md`） |

## 五、明确不做的事

写在路线图里，是为了防止以后反复讨论：

- **不保留旧界面**。旧 M3E、Vue、WebShell、Neo 拟态都已删除，不做灰度共存，不做双入口。
- **不为旧版本做数据兼容层**。快照格式变了就写迁移函数一次性转换，不维护多套解析。
- **不自建组件库**。Mochi 有的就用 Mochi，缺的才在 `:core:designsystem` 里加，且必须跨页面复用才允许进。
- **不引 Hilt / Koin**。当前规模手写 `AppContainer` 足够，多一个注解处理器只会拖慢构建。
- **不做多语言**。只有中文一种界面语言，不提前抽 `strings.xml` 的多语言结构（文案仍集中在资源文件）。
- **不追新 API 的时髦**。技术选型以「谷歌推荐 + 社区验证过」为准，预览版 API 只在有明确收益时用。

## 六、节奏建议

阶段之间有硬依赖，不能并行跳跃：

```text
M1 数据层归位 ──┬─→ M3 考试页 ──→ M4 课表页 ──→ M5 概览页
                ├─→ M2 状态层拆分 ──┘
                └─→ M6 设置页 ──→ M7 周边 ──→ M8 收尾
```

- **M1 和 M2 是纯重构**，没有用户可见变化，但它们是后面所有页面的地基。跳过它们直接迁页面，等于把 1773 行的 `TaskViewModel` 复制五遍。
- **M3 考试页**应该先做：它是最简单的列表页，能在低风险下验证 Mochi 的 Sheet 表单与增删改流程。
- **M4 课表页**风险最高，排在中间是因为它需要 M1/M2 的成果，又必须在概览之前（概览的今日时间轴依赖课表数据）。
- **M6 设置页**可以和其他页面并行推进，它不阻塞别人，但它是删掉旧外观模型的唯一时机。
