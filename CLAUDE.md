# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 先读什么

这个仓库的多数约束**不读就会做错**。按顺序看：

- [`AGENTS.md`](AGENTS.md) — 硬约束、单测即约束、发版规则、「静默失效」清单（提交前必读）
- [`README.md`](README.md) — 产品功能与发版规则
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — 分层、数据流、导航、设计系统、扩展点
- [`docs/NAMING.md`](docs/NAMING.md) — 文件 / 类型后缀 / 函数动词表的命名规则
- [`docs/DEFECTS.md`](docs/DEFECTS.md) — 未修缺陷与排查陷阱（接手先看「未修与待观察」）
- [`docs/ROADMAP.md`](docs/ROADMAP.md) — 剩余工作

本文是快速索引；与 AGENTS.md 或 docs 冲突时，以它们为准。

## 项目

洛阳理工学院教务客户端（洛理Lite）。Kotlin 能力层 + Jetpack Compose（Mochi）+ Glance 桌面小组件。
**只读访问教务接口，不修改任何教务数据。**

- 版本号唯一来源：`gradle.properties` 的 `luolit.versionName` / `luolit.versionCode`，代码只读 `BuildConfig`。
- `namespace = com.luolit.app`（R / BuildConfig 包路径），`applicationId = com.luolit.lite`（安装身份），两者刻意分离。

## 构建与测试

需要 **JDK 21**；Android SDK 路径写在 `local.properties` 的 `sdk.dir`（不入库）。
Gradle 9.9.3 由 wrapper 指定；Kotlin 2.5、Compose BOM 2026.12、minSdk 26 / targetSdk 37。
依赖版本唯一来源是 `gradle/libs.versions.toml`。

```bash
./gradlew :app:assembleDebug
```

提交前必须编译 + 跑单测 + lint：

```bash
./gradlew :app:testDebugUnitTest :core:data:testDebugUnitTest :app:lintDebug --console=plain
```

跑单个测试类 / 单个方法：

```bash
./gradlew :app:testDebugUnitTest --tests "com.luolit.app.NamingConventionTest"
./gradlew :app:testDebugUnitTest --tests "com.luolit.app.feature.overview.OverviewLogicTest.*"
```

其他模块的单测：`:core:model:testDebugUnitTest`、`:core:designsystem:testDebugUnitTest`。

- debug 产物：`app/build/outputs/apk/debug/app-debug.apk`；`assembleRelease` 走 R8，需要签名配置（缺失时出未签名包）。
- 签名配置在仓库外：`../LocalDevelopment/secrets/keystore.properties` + `keystore/luoli.jks`（本机），
  或环境变量 `LUOLIT_KEYSTORE_FILE` / `LUOLIT_KEYSTORE_PASSWORD` / `LUOLIT_KEY_ALIAS` / `LUOLIT_KEY_PASSWORD`（CI）。
  仓库里的 `keystore.properties.example` 只是模板，**密钥与密码永不入库**。
- `debug` 也刻意使用同一把正式签名 key（否则真机上 `adb install -r` 会因签名不同失败）；release 只带 `arm64-v8a`，debug 额外带 `x86_64` 供模拟器使用。
- release 包约 13.4 MiB，大头是 ONNX Runtime（压缩后 6.6 MB）与模型（3.7 MB）；ORT 版本直接决定包体（1.32 比 1.22 多 7 MB），升级前先量，NDK strip 对它没有收益。
- Robolectric 缓存由 `-Plit.tools.dir`（默认 `../tools`）推导；目录不存在时回退到它自己的默认缓存。
- Gradle 缓存放在非默认位置时自行 `export GRADLE_USER_HOME=<路径>`；具体路径不写进仓库。
- 工作区根的 `LocalDevelopment/` 放不入库的本地资料：`secrets/`（密钥）、`vendor/`（mochi-compose 源码，只查阅）、
  `screenshots/`、`builds/`、`notes/`。整个目录删掉不影响编译，只是出不了签名包。
- CI 只有一条：`.github/workflows/release.yml`（GitHub Actions，`v*` tag 触发出正式包并挂到 Release）；
  `.workflow/release.yml` 是 Gitee Go 的同版本，无公共构建机、当前不可用。其余编译、单测、lint 仍必须在本地跑。

### 发版

1. 改 `gradle.properties` 的 `luolit.versionName` / `luolit.versionCode`（`versionCode = 主*10000 + 次*100 + 修订`）。
2. 打轻量 tag：`git tag v<versionName>`（不要 `-a`；Gitee 会拒绝带隐藏邮箱的注释 tag）。
3. `./gradlew :app:assembleRelease`；前置 `checkVersionTag` 会校验三段式且 tag 与 versionName 同源。
   日常构建可加 `-Pluolit.skipVersionCheck=true` 跳过。
   推 tag 后 `.github/workflows/release.yml` 会在 GitHub Actions 上自动出包并发布 Release（签名走仓库 Secrets）。
   多人协作的分工见 [`AGENTS.md`](AGENTS.md) 的「多人协作」。

`assembleRelease` 成功 ≠ release 包能用。debug 不开 R8，「反射按类名创建、Java 侧没有静态调用点」的类只在真机暴露；
`app/proguard-rules.pro` 里已有 kotlinx.serialization、Glance、ONNX Runtime、`widget/**` 的 keep 规则，
以及 Room / WorkManager 的历史保护规则（当前依赖里并没有这两个库）。
**引入任何用反射创建对象的框架，先想 keep 规则。**

## 架构

### Gradle 模块与依赖方向

`:app` → `:core:data` → `:core:model`；`:app` → `:core:designsystem`。反向依赖不允许。

- **`:core:model`** — 课表 / 考试 / 成绩快照模型、学期代码、绩点与成绩范围等纯逻辑；不依赖 Android UI、app 或网络。
- **`:core:data`** — 唯一网络出口 `LitHttp` + `LitApi`、解析、持久化、各业务端口；不依赖 app / ui。平台能力（WebView 登录、ONNX 验证码识别）留在 app，经端口注入。
- **`:core:designsystem`** — Mochi 主题、色板（`LitPalette` / `CoursePalette`）、Ionicons 语义层（`LitIcons` / `LitIcon`）、
  四处复用的 `LitSettingsButton`、跨页状态胶囊 `LitStatusPill`、卡片标题胶囊 `LitCardTitle` 与卡片排版（`litCardPadding` / `emph`）；
  不依赖 `core:model` 或任何业务模块。
- **`:app`** — `feature/` 是包不是 Gradle 模块；每个页面一个垂直切片（`Screen` / `Mapper` / `UiState`），
  且 **`feature/` 不许 `import com.luolit.app.data`**（`FeatureBoundaryTest`）。

### app 内分层

- `LitApplication` 创建进程内唯一的 `AppContainer`（**手写 DI，不引 Hilt**）。
- `data/`：`Store` 是缓存数据门面；各域 Controller（`edu` / `campus` / `dav` / `checkin` / `exams` / `settings`）
  各自持有 `StateFlow`，协程生命周期跟进程走；`AppEvents` 管一次性事件（Toast / 打开网页 / 拉起支付页）；
  `SessionGate` 是账号代际，登录 / 退出 +1，在飞的刷新据此作废。
- `ui/`：`MainActivity` collect 各 Controller 的流，交给 `ui/native/NativeApp`；各页 ViewModel
  多数只转发 Controller 的状态与意图（`GradesViewModel` 例外，自己持有查询 / 学期状态并组合成 UiState）。
  `TaskViewModel` 只剩跨页状态与生命周期动作，**不再加转发方法或路由状态**。
- `feature/`：纯 UI + mapper + UiState，数据由 ViewModel 以参数传入。
- **状态用 `StateFlow`，事件用 `AppEvents`**：状态要可重放，事件只该发生一次。
  新增 `AppEvent` 时 `when` 会逼外壳处理；`EventConsumerTest` 要求有人 `emit` 就必须有人 `collect`。

### 导航

`NativeApp` = `MochiTabScaffold`（四个固定标签：概览 / 课表 / 考试 / 成绩）
加 `MochiNavHost`（推入页：`settings`、`setting/<page>`、`bath`、`checkin`）。
**不要手写 `Box` 叠加 + `BackHandler`**：预测性返回、右滑手势、返回键都由 `MochiNavHost` 提供。
设置首页不是标签，由四个标签页右上角的 `LitSettingsButton` 推入。

- 外部跳转（通知 / 小组件 / 概览卡片）统一走 `UiState.routeHint`，由 `NativeApp` 的 `normalizeHint()` 归一
  （`setting` / `settings` → `settings`）；不归一会静默跳不动。
- 推入页的 `when` 分支必须 `LaunchedEffect(Unit) { refresh() }`：Controller 初始是空状态，
  漏了就是「页面做完了，但进去一片空白」。
- 预测性返回要 `MochiNavHost(predictiveBack = true)` **和** manifest 的
  `android:enableOnBackInvokedCallback="true"` 同时成立；漏掉后者不报错，功能只是静默不存在。

### 三种存储

共用同一个 `litkb` SharedPreferences：

| 存什么 | 位置 | 退出登录时 |
|---|---|---|
| 主题、卡片排布、提醒开关、WebDAV 配置 | `PreferenceStore` | 保留（设备偏好） |
| 教务 / 校园卡 / 查寝 / 电费 cookie、账号信息、自动登录凭证 | `SessionStore` | 全清 |
| 快照、手动考试、余额、电费、浴室、查寝记录 | `Store` | 全清 |

凭据用 Android Keystore AES-256/GCM 加密后落盘；Keystore 不可用时退回明文而不是丢弃会话。
**教务与一校通是两套登录**，一边失效不能把另一边清掉；不保存 CAS 密码。
没有 Room / WorkManager / DataStore：快照、手动考试、电费历史是 `filesDir` 下的 JSON 文件，其余多数走 SharedPreferences；
定时刷新由 `ui/AutoRefreshScheduler` 在 `viewModelScope` 里轮询，**只在 App 进程存活时执行**。

### 桌面小组件

Glance（Compose）实现，一个 `GlanceAppWidget` 用 `SizeMode.Responsive` 覆盖紧凑 / 单栏 / 双栏。
只读 `Store` 落盘的 `snapshot.json`，不解析教务原始 JSON；颜色从 `LitPalette.toMochiColorScheme()` /
`CoursePalette` 生成，深浅读 `PreferenceStore.resolvedDark`（后台的 `configuration.uiMode` 不可信）；
点击一律 `actionStartActivity` 打开课表页。

## 硬约束与高频陷阱

- **界面一律用 Mochi**：不 import `androidx.compose.material*`（`MochiUiConventionTest`）。唯一例外是 Glance 小组件，但必须共用同一份色板。缺控件就用基础件拼。
- 两边都要用的东西抽到 `core:model` / `core:designsystem`，不各留一份。
- 中文文案硬编码在代码里，**不抽 `strings.xml`**（只有一种语言）。
- `combine` 最多 5 条流，超出打包成 data class。
- 图标名只在 `LitIcons` 写一次，页面不出现字符串字面量；两个常量不能指向同一个 Ionicons 名（`LitIconsTest`）。**新增一行设置项，`leadingIcon()` 必须补 key**，否则整组同一个图标。
- 对话框按钮是「先 `onClick`、再 `onDismissRequest`」：取消动作接在 dismiss 上时，点「确定」也会走一遍取消；取消类动作必须幂等。
- **「做完了」的判据是最外层用户能不能点到**，不是 Controller 写没写完：
  写方法先 `grep` 调用方；声明 Activity 就等于欠一个 `startActivity`；加状态字段问清谁写、谁读、谁清；
  改偏好读写先兼容旧格式；没有消费方的偏好不做开关；`override fun xxx() = Unit` 不算调用点。
- **单测就是约束的可执行版本**：测试红了通常意味着违反了某条约定，而不是测试写错了。各测试守什么见 AGENTS.md 的表。
- 新增纯函数先写测试；`TermCode` / `WeekAnchor` / `Gpa` 这类多处复用的规则，改动必须同步补用例。
- 界面没有渲染测试，版式与动效靠真机目测（模拟器不能替：Launcher 不响应合成触摸、教务要真实账号）。

## 扩展点速查

- **加页面**：`NativeDestination`（进标签栏）或 `NativeApp` 的 `when` 加推入路由；建 `feature/<name>/` 三件套与 `ui/<name>/` ViewModel；推入页记得 `refresh()` 与兜底入口（`PushedPageEntryTest` 守着）。
- **加数据字段**：字段映射集中在 `DataService.toLesson/toExam`；模型加字段后 `Snapshot` 的 `ignoreUnknownKeys` 自动兼容旧快照。
- **加图标**：只在 `LitIcons` 加常量，跑 `LitIconsTest`。
- **给小组件加字段**：界面先算好结果写进 prefs，小组件只读结果、不自己判断系统状态；写盘要在 `refresh()` 之前。

## 提交

```
type(scope) : subject
```

`type` 限 `feat` / `fix` / `docs` / `style` / `refactor` / `perf` / `test` / `build` / `revert` / `chore`；
`subject` ≤ 50 字，说清**改了什么、为什么**。一个可验证的完整改动一次提交。
每次 commit 后要向用户说明改了哪些文件、为什么、测试结果。
