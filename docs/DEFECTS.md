# 洛理Lite 缺陷与遗留

> 更新于 2026-12-05。这份文档只记**现在不对的东西**：未修的缺陷、结构性问题、排查时踩过的坑。
> 「以后想做什么」在 [`ROADMAP.md`](./ROADMAP.md)；分层与机制在 [`ARCHITECTURE.md`](./ARCHITECTURE.md)。
>
> 2026-12-05 两轮排查把 P0 / P1 / P2 全部清完（D1–D20）。已修条目压缩成文末的索引表，
> 完整修复过程（为什么会丢、怎么在真机上验的）留在 git 提交说明里，不在这里重复。

## 怎么读

每条都带**证据**（文件 + 函数名 + 怎么查到的）。行号会漂，**函数名和 `grep` 命令不会**。
这个项目栽过好几次「代码齐全、manifest 齐全、点了没反应、不报错不崩溃」——
这类问题读代码看不出来，只能 `grep` 确认「有没有消费方」。

严重度按「用户能不能感知」分，不按代码难看程度分：

| 级别 | 含义 |
|---|---|
| **P0** | 用户能直接撞上：功能不生效、行为错 |
| **P1** | 能力写好了但没有入口，用户以为「这个 App 没这功能」 |
| **P2** | 技术债与文档失真，不影响使用，但会误导后来的人 |

---

## 未修与待观察

### U1 · `MainActivity` 一个文件装了 16 条状态流、4 个 launcher（P2）

`MainActivity.kt` 428 行、只有一个 `fun`。16 个 `collectAsState`、4 个
`rememberLauncherForActivityResult`（登录 / 绑卡 / 支付 / 查寝网页）全挤在一个 composable 里，
状态与副作用混在一起。每加一个页面都要改它，改错了没有测试能拦。

拆的时候注意：`EXTRA_ROUTE` 与小组件的启动意图都指进这个 Activity，
**先确认没有第二条启动路径**，再动 launcher 的归属。

### U2 · 两个千行文件（P2）

| 文件 | 行数 | 问题 |
|---|---|---|
| `feature/settings/SettingsMapper.kt` | 1085 | 20 个 `fun`。加一行设置要在千行文件里找位置；`SettingsMapperTest` 只守副标题长度 |
| `feature/overview/OverviewScreen.kt` | 1324 | 23 个私有 composable，改一处要滑很久 |

两个文件都是「一个文件一个页面的全部编排」。拆成「卡片 / 分组各自的 builder」即可，
不需要新模块。

### U3 · 小组件「哪天有课」有两份实现（P2，最值得先修）

`widget/WidgetRows.kt` 直接在原始 JSON 上遍历周与课，绕过 `core:model` 的 `Snapshot`。
结果是同一条规则两份实现：`WidgetRows` 的「哪天有课」与 `Snapshot` 的日期判定。

这与当年 `CoursePalette` 两份色号算法**同形**——那次的结果是「同一门课在课表页与小组件
颜色不同」。字段一变就会改一处漏一处，而 `CourseColorConsistencyTest` 只守颜色，守不到这里。

### U4 · `login/` 四个 WebView Activity 各复制一份样板（P2）

`CardLoginActivity` / `CardPayWebActivity` / `CheckinWebActivity` / `LoginActivity` 里，
`applyBarAppearance` / `applyInsets` / `dp` / `maybeFillCas` 各有一份，约 200 行重复，没有公共基类。
改一处状态栏样式要改四遍。

### U5 · `CardController` / `PowerController` 高度对称（P2）

`adoptInfo` / `applyProbeResult` / `canRecharge` / `fetch` 各一份。校园卡与电费的 SSO 探测逻辑
本来是同一条路（换票路径不同），现在改一处必须记得改另一处。

### U6 · `OverviewLogic` 里 3 个函数生产代码零引用（P2）

`progressLabel` / `timeSlotsOf` / `dayBoundsOf` —— 只有 `OverviewLogicTest` 在调。
**测试在守已经不被界面使用的实现，全绿给的是假安全感。**

处置二选一：界面真的该用（比如时间轴本可以用 `timeSlotsOf`）就接回去；确定不用就连测试一起删。
不要留着「有测试覆盖」的假象。

> 判零引用时要先排除四类误报：`override` 实现、`vm::foo` 方法引用、
> `@JavascriptInterface` 与反射入口、`@Preview` 里的空实现。这四类不在 Kotlin 调用图里。

### U7 · `OverviewSection.Grades` 那一格放的是「寝室电费」（P2）

枚举名与语义错位：`Grades("寝室电费")`。那一格原来是「学业」卡，换成电费后名字没跟着改。
代码里有注释说明，但读代码的人第一眼会以为概览有成绩卡 —— 这次整理文档时就误写过一次。

改名 `Power` 会破坏已存偏好（`overviewOrder` 存的是枚举 `name`），需要一次迁移：
读到旧名 `Grades` 时映射成 `Power`，写回新名。不急，但改的时候别忘这条。

---

## 已修索引（D1–D20）

一行一条，只留「问题 → 根因 / 修法」。要看完整推演与真机验证数据，用编号去 `git log --grep`。

| 编号 | 问题 | 根因 / 修法 |
|---|---|---|
| D1 | 教务与校园卡的定时刷新整条链没有界面入口 | 迁移时丢了入口。新增 `RefreshController`，设置 → 自动刷新 |
| D2 | 概览卡片的排序与显隐没有编辑入口 | 模型与持久化早就通了，入口缺失。补设置 → 概览卡片页 |
| D3 | `MainActivity` 的 `overviewLayout` 每次重组都新建 | 没有 `remember`，每帧重算排布 |
| D4 | 校园卡「解绑」没有界面入口 | 能力齐全、零调用。入口放设置 → 账户 |
| D5 | SSO 自动重登的诊断入口全部悬空 | 三个诊断方法零调用。收进设置 → 账户 → 诊断 |
| D6 | `TaskViewModel` 里 18 个零调用方法 | 多数不是死代码，是**没接线**。分四类：能力缺失 / 已被取代 / 纯冗余 / 旧界面残留 |
| D7 | `versionName` 与 tag 未对齐 | 更新检查会死循环。`checkVersionTag` 在发版前挡住 |
| D8 | 诊断页未做 | 补设置 → 诊断（日志、会话、凭证状态） |
| D9 | `AutoRefreshScheduler` 的注释在说谎 | 随 D1 一起改正 |
| D10 | `local.properties` 的 lint Error | 本机环境问题，仓库无需改动 |
| D11 | 同一张卡充完第一次，第二次点充值静默失效 | `payRequest` 被 `recharge()` 当门禁读，清零方 `consumePayRequest()` 零调用。接上清零 |
| D12 | 自动重登没有节流，成功也可能一天登 96 次 | 成功分支也加最小间隔 20 分钟 + 日上限 8 次。熔断挡不住「成功但没效果」 |
| D13 | release 包起不来：R8 删掉了 Room 的构造器 | `WorkDatabase_Impl` 由反射创建，Java 侧无静态调用点。补 keep 规则 |
| D14 | release 包的桌面小组件永远停在加载占位 | 同上，Glance 整套被 R8 删掉。补 `-keep class androidx.glance.**` |
| D15 | 「从网盘取回」永远无法完成（P0） | 迁到原生设置页时，导入确认弹层没搬，留下三个空壳。补 `MochiConfirmationDialog` |
| D16 | 提醒健康只诊断、不给出口（P1） | 缺通知权限时只说「还差权限」。补跳转系统设置，`ON_RESUME` 回来重查 |
| D17 | `themeLight` / `themeDark` 是死键（P2） | README 承诺了一个渲染层从没读过的功能。删键、删导出/导入、删承诺 |
| D18 | 迁移后残留的零调用包装（P2） | D6 的同形复发。删 `requestDavImport` 等四个转发、`Phase.DavSetup`、`toggleDark`、`submitSign` |
| D19 | 网盘应用密码只能存下最后一个字符 | 受控输入框 `value` 写成字面量 `""`，每次重组清空缓冲。绑 `remember` 草稿，并加源码守卫 |
| D20 | 点「导入」后界面说「已取消导入」 | Mochi 对话框**先 onClick 再 onDismissRequest**。取消回调必须幂等 |

D1–D6、D8–D9、D15–D20 都有对应的回归测试；D7 / D10 是发布流程与本机环境，没有测试。

---

## 明确不是缺陷的（防止重复误判）

这几条看代码很像缺陷，实际已经通了。写下来免得下次又怀疑一遍：

**充值与绑卡是通的，只是不走 `TaskViewModel`。**
链路是 `container.card.recharge(amount)` → `CardController` 拿到 `payUrl` →
`events.emit(AppEvent.OpenPay(url, "card"))` → `MainActivity` 收事件 → `payLauncher`
拉起 `CardPayWebActivity`。真正的通道是 `AppEvent`。

**但「字段没人读」不等于「字段无害」**（D11 的教训）：`payRequest` 在「没人读」和
「挡住第二次充值」之间同时成立。判据要问「谁**写**它、谁**清**它」，不是只问「谁读它」。

**绑卡同理**：`bindRequest` 由 `MainActivity` 订阅，`onBindCard = container.card::requestBind`
→ 拉起 `CardLoginActivity`。

**保活是独立链路，不属于定时刷新。**
`keepAliveOn` 有界面（设置 → 提醒 → 后台保活）、有 `KeepAliveScheduler` 全套、
有 `KeepAliveProbeJob` 看门狗。它和 `AutoRefreshScheduler` 只共用
「`checkDue` 里顺手 `KeepAliveScheduler.sync` 一下」这一根线。

**`reloadSnapshotFromStore` 不是死代码。**
它作为 `vm::reloadSnapshotFromStore` 传给 `StoreGradesRepository`，是回调，不是直接调用。
**方法引用不算零调用**——这是统计脚本最爱出错的地方。

**`ThemeMode` 默认 `Light` 不是 bug。**
全新安装不跟随系统深色是设计选择（旧版当时是深色才落深色）；想跟随系统，设置 → 外观可切。
`dynamicColor` 默认开，指的是「跟随壁纸取色」，与深浅是两件事。

**小组件不判断系统深浅不是 bug。**
它读 `PreferenceStore.resolvedDark`（界面算好写盘的结果）。后台渲染路径上
`configuration.uiMode` 读到的是旧值，自己判断会出「跟随系统 + 系统深色时卡片是白的」。

---

## 性能基线（2026-12-05 实测，用于以后判断「是不是变慢了」）

**设备**：Redmi zorn / 1440×3200 / 600dpi / **120Hz**（`mActiveRenderFrameRate=120`）。
120Hz 下理想帧时间 8.3ms，所以 p50 超过 16ms 就已经掉到 60fps 以下。

**方法**：

```bash
adb shell dumpsys gfxinfo com.luolit.lite reset
# 上下滑动三次
adb shell dumpsys gfxinfo com.luolit.lite | sed -n '5,16p'
```

**数据**（同一台机器、同一组手势）：

| 页面 | debug 包 p50 | release 包 p50 | janky（debug → release） |
|---|---|---|---|
| 设置首页（`MochiLazyCompactTitleScaffold`） | 10ms | **7ms** | 0.4% → 0.2% |
| 概览（`MochiLazyLargeTitleScaffold`） | 28ms | **14ms** | 0.5% → 0.2% |
| 课表（`MochiLazyLargeTitleScaffold`） | **34ms** | **11ms** | 11.1% → **0%** |
| 系统设置页（对照，非本应用） | 5ms | 5ms | 0.16% |

冷启动（release，`am start -W` 三次）：**266 / 277 / 314ms**。

**液态玻璃的代价**（release 包，设置里的「液态玻璃」开关切换后重测）：

| 页面 | 玻璃开 | 玻璃关 |
|---|---|---|
| 概览 | 12~14ms | **5ms** |
| 课表 | 11ms | **5ms** |

关掉后两个页面都是满帧（120Hz 理想 8.3ms，5ms 说明还有余量）。
**这一条是「关掉能换到什么」的实测依据**，不是猜的。

**推入动画（点齿轮进设置页）的代价** —— 这一项和滚动是两回事，必须单独测：

| 配置 | p50 | janky |
|---|---|---|
| 圆角开 + 玻璃开（原始） | 21~28ms | 3~10% |
| 圆角开 + 玻璃关 | 23~25ms | 3~5% |
| **圆角关 + 玻璃开（现在的默认）** | **11~14ms** | **0.5%** |
| 圆角关 + 玻璃关 | 6~9ms | 0.6% |
| 系统设置页推入（对照） | 5ms | 1% |

**主因是转场圆角，不是玻璃。** 关掉玻璃只从 28 降到 24，关掉圆角直接从 28 降到 12。
`framestats` 拆开看得很清楚：动画期间 UI 线程几乎空闲（录制命令 0.3ms），
**GPU 提交 p50 8.8ms / p90 16.7ms** —— 瓶颈在离屏层。

原因是 `MochiNavHost` 开着圆角时每帧要走 `clipPath` +
`occluderMask.clearOutside` 的整屏 EvenOdd DstOut 清除 + `saveLayer`，
1440×3200 上就是 460 万像素的 FBO 反复分配合成。

所以 `NativeApp` 里传了 `corners = MochiScreenCorners.None`。**静态页面外观不变**，
差别只在转场那 300ms 里页面边缘是直角；而且 `underScale = 1f`（下层页不缩放），
正常推入/返回时边缘本来就在屏幕外。如果以后 Mochi 优化了这条遮罩路径，删掉那行即可。

**结论**：

1. **滚动卡顿的主因是 debug 包**，不是 Mochi。同一个页面 release 比 debug 快
   2~3 倍 —— 这是 Compose 在未优化构建下的固有开销（运行时校验、未内联的
   lambda、无 R8 的常量折叠）。**「感觉卡」先确认装的是不是 release。**
2. **液态玻璃是第二位的、但真实的开销**：release 包上也能吃掉一半的帧预算
   （12ms vs 5ms）。所以加了「液态玻璃」总开关（`PreferenceStore.glassEffect`
   → `LitTheme(glass = …)` → `materials` 重建），默认开着，觉得卡的用户可以关。
3. **大标题页面比紧凑标题页略慢**（release 14 vs 7ms），这是大标题折叠 +
   顶栏模糊的代价。关掉玻璃后这个差距基本消失。
4. **推入动画慢在 GPU 的圆角遮罩**，见上表。这一条和「页面内容多少」无关 ——
   进内容极少的「外观」页和进有九个分组的设置首页，帧率一样差。

**以后测性能的规矩**：

- 一律用 **release 包**测，debug 的数字只能用来做「改前 / 改后」的相对比较；
- 看 `dumpsys gfxinfo` 时先看 **GPU percentile** —— 滚动时它只有 4~5ms 就说明
  不是渲染管线的问题，别往 `graphicsLayer` / 阴影上找；**动画时反过来**，
  GPU 提交涨到 8ms 以上就说明是离屏层，别去查重组；
- 要逐段拆，用 `dumpsys gfxinfo <pkg> framestats` 算
  `PerformTraversalsStart→DrawStart`（measure/layout）、
  `DrawStart→SyncQueued`、`IssueDrawCommandsStart→SwapBuffers` 各段；
- **改完记得切回默认再测一次**，确认是开关在起作用而不是缓存（这次就靠
  「关→5ms、再开→12ms」两步才敢下结论）。
