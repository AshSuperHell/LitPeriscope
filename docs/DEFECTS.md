# 洛理Lite 缺陷清单

> 更新于 2026-12-05。这份文档只记**现在不对的东西**，不记「以后想做什么」——
> 那部分在 `ROADMAP.md`。两者分开的理由：路线图是推进计划，缺陷是会过期的事实，
> 混在一起会让路线图变成长病历，读到第三十条已经不知道哪些还成立。
>
> **2026-12-05 这一轮把 P0 / P1 / P2 全部清完**：D1–D6、D8、D9 已修复，
> D7 见文末（tag 已对齐），D10 是本机环境、随 D3 一起处理了。
>
> **同日第二轮反向排查**（从接口与偏好两端反查「谁调用」）又查出 5 条，见文末
> 「第二轮排查」。其中 D15 是 P0，同样是**迁移时丢的**。

**已修复的条目整段保留、标题加 `~~删除线~~`，并在开头写清「怎么修的」。**
删掉整段的话，下一个人会重新怀疑一遍同一件事，等于白查。

## 怎么读这份清单

每条都带**证据**（文件 + 行号 + 怎么查到的），因为这份项目已经栽过好几次
「代码齐全、manifest 齐全、点了没反应、不报错不崩溃」—— 这类问题靠读代码看不出来，
只能靠 `grep` 确认「有没有消费方」。**证据比结论重要**，行号会漂，`grep` 命令不会。

严重度按「用户能不能感知到」分，不按「代码难看程度」分：

| 级别 | 含义 |
|---|---|
| **P0** | 用户能直接撞上：功能不生效、行为错、每次重组的真实开销 |
| **P1** | 能力写好了但没有入口。用户需要它时找不到，表现为「这个 App 没有这个功能」 |
| **P2** | 技术债与文档失真。不影响使用，但会误导后来的人 |

---

## P0

### ~~D1 · 教务与校园卡的定时刷新整条链没有界面入口（功能回归）~~ **已修复 2026-12-05**

**怎么修的（原诊断保留在下面，因为「为什么会丢」比「改了什么」更值得记）**

1. 新增 `data/settings/RefreshController`（`app/src/main/java/com/luolit/app/data/settings/`）：
   读写偏好里的四个键，不缓存自己的副本。**偏好是唯一事实来源** ——
   这条是修法的核心，不是顺手写的风格。
2. `AutoRefreshScheduler` 不再收 `UiState`，改成每轮 tick 直接读偏好现场算到期。
   参数从 `(store, scope, state, onTouchPrefs, …)` 缩成 `(store, scope, onRefresh*, canAutoLoginEdu, onTick)`。
3. `UiState` 里的 `eduRefresh` / `cardRefresh` 两个字段与 `AutoRefreshUi` 数据类型
   **整段删除**。它们就是「第二份内存副本」，留着必然再次不同步。
4. 设置页新增「自动刷新」分组页（`SettingsPage.Refresh`），四行：
   教务开关 / 教务间隔 / 校园卡开关 / 校园卡间隔。间隔只在开着时出现。
5. `TaskViewModel` 的 `setAutoRefresh` / `setAutoRefreshMinutes` 两个转发方法删除，
   原位置写了注释说明「不要再加回来」。

**与「自动重登开关」的区别（这是本次没有沿用上一条判据的关键）**

上一条的判据是「看有没有凭证，不要让用户拨开关」。定时刷新**反过来**：
它的代价是真实的（后台请求、耗电、可能撞教务风控），必须由用户知情地选择，
所以它就该是一个显式的开关、且默认关着。两件事看起来都是「要不要自动做」，
但一个是「用户不需要学的能力」，一个是「用户需要权衡的代价」。

**验证**：`:app:testDebugUnitTest` 506 条通过（新增 5 条）；
`lintDebug` 从 3 个 Error 降到 0；`assembleDebug` 通过。
真机未验（需要等一个真实间隔）。

**原始诊断**

`AutoRefreshScheduler.checkDue()`（`app/.../ui/AutoRefreshScheduler.kt:74`）要跑起来，
第一个条件是 `state.value.eduRefresh.due(now)`；而 `due()`（`TaskViewModel.kt:36`）
第一项就是 `enabled`，`AutoRefreshUi.enabled` 默认 `false`（`:31`）。

能把 `enabled` 改成 `true` 的路径只有一条：

```
AutoRefreshScheduler.setEnabled()  ← TaskViewModel.setAutoRefresh()  ← 零调用
        (AutoRefreshScheduler.kt:41)      (TaskViewModel.kt:348)
```

所以 `checkDue()` 里两个 `if (...due(now))` 恒为假，**教务数据、校园卡余额、寝室电费
的定时刷新从不执行**。进程存活时每 60 秒醒一次，醒来什么也不做。

**这不是从没做过，是搬界面时丢的。**
旧版有 Web 桥供 Vue 界面调：

```
$ git grep -n "setAutoRefresh" 73a7f30 -- app/src/main/java
73a7f30:.../ui/TaskViewModel.kt:1544:  open fun setAutoRefresh(scope: String, on: Boolean) {
73a7f30:.../ui/web/WebBridge.kt:220:    fun setAutoRefresh(scope: String, on: Boolean) = onUi { vm.setAutoRefresh(scope, on) }
```

`WebBridge` 随 Web 界面在 `4537e52`（迁到 M3E 原生界面）一起删除，
原生界面没有补上这两行开关，`TaskViewModel` 的转发方法就成了孤儿。

**两种用户的两种坏法**（这点比「完全死掉」更麻烦）：

1. **全新安装 / 从没拨过开关**：`autoEduRefreshOn` 是 `off`，链子死透，界面上也看不到
   它存在。用户以为「数据会自己更新」，实际只有手动下拉或切页时才更新。
2. **从 Web 版升级、当年拨开过的老用户**：`shared_prefs` 里仍是 `"on"`，
   `TaskViewModel:84-93` 初始化时读进去 → `enabled = true` → **链子是活的**，
   会每 `autoEduRefreshMinutes`（默认 60）分钟真的去刷一次教务和校园卡 ——
   但界面上**没有任何地方能关掉它**。

第 2 种是「有消费方、没界面」，和本项目反复踩的那个坑同形
（`navOrder/Hidden` 是「有界面、没消费方」的反面）。

**反证：这链子当初是活的。** `logout()` 里还在写：

```kotlin
// TaskViewModel.kt:177-179
// 账号都退了，定时刷新也一并停掉；凭证已清，不会再有静默登录
store.preference.autoEduRefreshOn = false
store.preference.autoCardRefreshOn = false
```

`CampusCoordinator.unbind()`（`:195`）同样写 `autoCardRefreshOn = false`。
两处都在「往一个没人拨的方向写默认值」。

**注意别和保活混淆。** 设置页「提醒」组的 `notify-keepalive`（每 15 分钟续一次会话）
是**另一条独立链路**：`KeepAliveProbeJob` + `AlarmManager`，只看
`keepAliveOn`（`PreferenceStore.kt:168`），走 `KeepAliveReceiver` →
`CasAutoAuth`，续的是 CAS 会话、不刷业务数据。它现在是好的。
所以「设置页有个保活开关」不能当成「定时刷新已经有了」。

**当时考虑的两条路（实际选了 A，但实现方式比 A 更彻底）**

- **A（推荐）补界面入口**：最终选了这条。但**没有**按原计划「接上
  `setAutoRefresh` / `setAutoRefreshMinutes` 即可、`AutoRefreshScheduler` 一行都不用改」——
  那两个转发方法本身就是问题的成因（它们守着一份没人拨的内存副本）。
  实际做的是把中间层整个拿掉，让调度器直接读偏好。
- **B 整条删掉**：`KeepAliveScheduler.sync` 那行（原 `AutoRefreshScheduler.kt:75`）
  确实靠这个 60 秒循环兜底调用，所以删链子要额外搬代码 —— 这也是选 A 的原因之一。

**留给下一次验证的**：真机上拨开开关、把间隔调成 30 分钟，
观察概览页「上次读到数据」是否自己往前走，或看 `auth-diag.log` 有没有新的教务请求。

---

### ~~D2 · 概览卡片的排序与显隐没有编辑入口~~ **已修复 2026-12-05**

**怎么修的**

设置页新增「概览卡片」分组页（`SettingsPage.Overview`，紧跟「外观」——两者都是
「首页长什么样」）。每张卡一行，三样东西挤在一行里：上移、下移、显隐开关。

- 新行类型 `SettingsRowUi.Sortable`：`canHide` / `canUp` / `canDown` 全由 mapper
  算好，页面只画。用 `MochiListRow` 的 `trailing` 槽自己拼（两个 32dp 圆形箭头按钮
  + `MochiSwitch`），**不用 `value`** —— 那个在有副标题时会挤进标题行。
- 最后一张可见的卡：开关 `enabled = canHide`（不要写成 `canHide || visible`，
  那个表达式恒为 true，等于没限制），副标题写「最后一张，不能隐藏」。
- 隐藏的卡**留在列表里、保留原位置**，只是开关关着。
- 写入口：`SettingsViewModel` 拿 `StateFlow<OverviewLayout>` + `OverviewLayoutWriter`，
  后者由 `TaskViewModel` 实现（三个方法名与原来一模一样，只是改成 `override`）。
  改完概览页立刻重组，因为吃的是同一条流。

**原始诊断**

**现象**
`OverviewLayout`（`app/.../feature/overview/OverviewLayout.kt`）模型是完整的：

| 成员 | 作用 |
|---|---|
| `order` / `hidden` | 顺序 + 隐藏集 |
| `visible` / `isVisible` / `canHide` | 「至少留一张卡」的规则就写在 `canHide` 里 |
| `withVisible` | 开关单张卡 |
| `moved` | 上移/下移一格，隐藏项跟着挪位置 |
| `encodeOrder` / `encodeHidden` / `parse` | 持久化，含脏数据容错 |
| `Default` | 恢复默认 |

概览页**真的按它渲染**（`OverviewViewModel` 收 `StateFlow<OverviewLayout>`），
`TaskViewModel:94` 也真的从偏好里 `parse` 出来了。缺的只有写入口：

```
$ git grep -n "moveOverviewSection\|setOverviewSectionVisible\|resetOverview" -- app/src
TaskViewModel.kt:386:  open fun moveOverviewSection(...)
TaskViewModel.kt:390:  open fun setOverviewSectionVisible(...)
TaskViewModel.kt:394:  open fun resetOverview()
OverviewViewModel.kt:137: （注释）排布的修改入口只有 TaskViewModel.moveOverviewSection 那一组
```

三个定义，零调用。`OverviewViewModel:137` 那句注释指着的那一组，本身没有消费方。

**影响**
用户不能调卡片顺序、不能隐藏不用的卡（比如没住校的人想关掉「寝室电费」）。
偏好可以读可以写，但只能手改 shared_prefs。

**修法**
设置页加一个「概览卡片」分组或弹层：每张卡一行（开关 + 上移/下移），
底部一个「恢复默认」。`canHide` 返回 false 的那张要显式标「固定」而不是
「开了但点不动」—— 后者会被读成 bug。

**验证**
改完顺序回概览页，卡片顺序立刻变（`TaskViewModel` 持有这条流就是为了这个）；
杀掉进程重开，排布还在。

---

### ~~D3 · `MainActivity` 的 `overviewLayout` 每次重组都新建~~ **已修复 2026-12-05**

**怎么修的**：整条链连 `stateIn` 一起放进 `remember(vm)`，scope 从
`rememberCoroutineScope()` 换成 `vm.viewModelScope`（它不随重组换新，
流的生命周期与 ViewModel 对齐）：

```kotlin
val overviewLayout: StateFlow<OverviewLayout> = remember(vm) {
    vm.state.map { it.overview }
        .distinctUntilChanged()
        .stateIn(vm.viewModelScope, SharingStarted.Eagerly, vm.state.value.overview)
}
```

**验证**：`lintDebug --rerun-tasks` 从 3 个 Error 降到 **0**；
`FlowOperatorInvokedInComposition` 与 `StateFlowValueCalledInComposition` 都消失。
顺带把 `local.properties` 那条第也是本机唯一剩下的 Error 一起处理了（见 D10）。

**原始诊断**

**现象**

```kotlin
// MainActivity.kt:102-108
val overviewLayout: StateFlow<OverviewLayout> = remember(vm) {
    vm.state.map { it.overview }.distinctUntilChanged()
}.stateIn(                                  // ← .stateIn 落在 remember 外面
    scope = rememberCoroutineScope(),
    started = SharingStarted.Eagerly,
    initialValue = vm.state.value.overview,
)
```

`remember(vm)` 只包住了上游的 `map`，`.stateIn(...)` 不在里面。

**影响**
每次 `MainActivity` 的这块 composition 重组（切标签回来、弹层开合、
`appearance` / `cardState` / `powerState` 变化都会触发），都会新建一个
`SharingStarted.Eagerly` 的 StateFlow 并起一条 collect 协程；旧的不会停，
一直到 composition 销毁为止。同时 `rememberCoroutineScope()` 也在重组时换新
（它自己是 remember 的，但被当作新 StateFlow 的 scope 用），旧 scope 里的协程
跟着旧 flow 一起滞留。

**这是 lint 报的两个 Error**：

```
FlowOperatorInvokedInComposition    MainActivity.kt:104
StateFlowValueCalledInComposition   MainActivity.kt:107
```

**当时的修法草案（已按此实现，留档）**
把整条链放进 `remember`，scope 用 `viewModelScope`。
`initialValue` 只在这个 lambda 里读一次，`StateFlowValueCalledInComposition` 一并消失。

---

## P1

### ~~D4 · 校园卡「解绑」没有界面入口~~ **已修复 2026-12-05**

**怎么修的**

账户组在「统一身份」下面加一行「解绑校园卡」，只在 `cardLoggedIn || cardExpired`
时出现（从没绑过的人不需要这一行）。`destructive = true`，标题用警示色；
点它先弹 `MochiConfirmationDialog`，文案写明「会清掉余额、寝室电费、澡堂用水码
与统一身份凭证，课表成绩网盘不受影响」—— 它比「清除统一身份凭证」重，必须说清。

动作由设置页直接调 `container.campus.unbind()` + `container.refresh.refresh()`
（后者让「自动刷新」那两行跟着变，`unbind()` 已经把 `autoCardRefreshOn` 写成 false）。
`TaskViewModel.unbindCard()` 那个零调用的包装一并删除。

**顺带**：上一轮在 `unbind()` 里加的「清熔断标记」现在真的会执行了。

**原始诊断**

**现象**

```
$ git grep -n "unbind" -- app/src/main
CampusCoordinator.kt:180:  fun unbind() { ... }        ← 真身，能跑
TaskViewModel.kt:327:      open fun unbindCard() { ... }  ← 包装，零调用
```

设置页「账户」组五行（`account-who` / `account-edu` / `account-card` /
`account-last-sync` / `account-login`）与「自动登录」组四行，都没有解绑。
`grep -n "解绑" app/src/main` 的结果全在**注释**里，没有一处 `title = "解绑"`。

**影响**
用户绑过一次卡之后没法解绑。现在能做的只有：
清除统一身份凭证（`clearSsoCredentials`，只清凭证，卡与电费缓存还在）、
或完全退出登录（`fullLogout`，把网盘配置和提醒也一起清了）。

**顺带**：上一轮刚在 `unbind()` 里加的「解绑时清掉熔断标记」
（`CampusCoordinator.kt:191-193`）目前**永远不会执行** —— 因为没人调 `unbind()`。
那处修复等这个入口接上才有效。

**修法**
设置页「账户」组加一行「解绑校园卡」，走二次确认。
不要放在概览页卡片上 —— 解绑是跨域的重动作，不适合出现在随手滑的地方。

**验证**
绑定 → 解绑 → 余额卡回到「未绑定」、电费清空、`credentials.sso` 被清。

---

### ~~D5 · SSO 自动重登的诊断入口全部悬空~~ **已修复 2026-12-05**

**怎么修的**

自动登录组在「统一身份凭证」下面加一行「立即重试自动登录」，**只在
`sso.enabled && blockedReason` 非空时出现** —— 平时不打扰，熔断了才给出口。

- 新增 `CampusCoordinator.retryAutoLogin()`：只清 `ssoAutoBlockedReason` 与
  `ssoAutoLastFailAt`，**不动现有会话**。与已删除的 `testAutoLogin` 的差别就在这里：
  那个会先清 TGC 与子站会话（诊断用），而用户只是被动态码挡过一次时，
  清会话等于把还能用的余额也踢掉。
- `force = true` 是有意的：熔断之后 TGC 通常已不可用，不强制就会走
  「复用现有会话」那条捷径，返回成功却什么也没做。
- 结果（成功摘要 / 失败原因）以 `Info` 行贴在下面，不只弹个 toast 就没了。
- `simulateOffline` / `testAutoLogin` / `disableSsoAuto` 三个转发**删除**，
  连同它们专用的 `CardController.markOffline` / `prepareProbe`、
  `PowerController.markOffline` / `prepareProbe` —— 全部零调用。

**原始诊断**

**现象**

```
$ git grep -n "simulateSsoOffline\|testSsoAutoLogin\|disableSsoAuto" -- app/src/main
TaskViewModel.kt:339:  open fun simulateSsoOffline() = container.campus.simulateOffline()
TaskViewModel.kt:341:  open fun testSsoAutoLogin() = container.campus.testAutoLogin()
TaskViewModel.kt:343:  open fun disableSsoAuto() = container.sso.clearCredentials()
```

三个都是零调用。对应真身都在，而且都能跑（`CampusCoordinator.kt:50` / `:69`），
还会 `events.toast("已模拟掉线（保留账号密码）")` / `"自动重登测试成功"` ——
事件通道是通的，只是没人触发。

**影响**
自动重登出问题时（最常见是被企业微信动态码挡住），用户没有「立刻试一次」的手段，
只能等它下次自己撞上，而撞上之后就熔断了（`ssoAutoBlockedReason` 非空，
`canAttempt` 返回 false，永久停手）。设置页现在只说「被动态码挡住，需手动登一次」，
但**没有一个按钮能替用户做这件事**。

上一轮撤掉开关、改成「有凭证就试」之后，这个「手动试一次」反而更该有：
以前用户可以通过关掉再打开开关来重试（虽然那也不该是重试的正确形态）。

**修法**
「自动登录」组加一行「立即重试自动登记录」——重试前先清 `ssoAutoBlockedReason`
与 `ssoAutoLastFailAt`，否则 `canAttempt` 会直接挡住。
`simulateOffline` 是开发期工具，**不要**放界面（真正在用的用户点了只会掉线）。
`disableSsoAuto` 已被设置页的 `clearSsoCredentials` 取代，直接删。

**验证**
真机上制造一次熔断（或手写 `ssoAutoBlockedReason`），点重试，看是否真的重新走 CAS。

---

### ~~D6 · `TaskViewModel` 里 18 个零调用方法（**多数不是死代码，是没接线**）~~ **已修复 2026-12-05**

**怎么修的**

按四类分别处理，**没有整批删**：

| 类 | 处理 |
|---|---|
| 能力缺失（`unbindCard` / `setOverviewSectionVisible` / `resetOverview` / `simulateSsoOffline` / `testSsoAutoLogin`） | 前三个接上界面（D2 / D4）；后两个**删掉**——它们会主动清掉还能用的会话，给用户点只会把人踢下线，真正的需求是「立即重试」（D5） |
| 已被更好的路取代（充值、绑卡、支付回调 7 个） | 删。真实链路一直是 `AppEvent.OpenPay` 与 `container.card.ui.bindRequest` |
| 纯冗余包装（DAV 11 个、`onCardCookie`、`dismissDavMessage`） | 删。设置页与 `MainActivity` 早就直连 |
| 旧界面残留（`onWeek` / `jumpToWeekOfToday` / `onGradeQuery` / `onGradeTerm`） | 删。周次归 `ScheduleViewModel`，成绩归 `GradesViewModel` |

`UiState.toast` / `gradeTerm` / `gradeQuery` 三个零消费方字段一并删除。
`fullLogout` 里那句「已完全退出」原来写进 `toast` 字段（**没人读，等于静默丢失**），
改成 `container.events.toast(...)`。

`TaskViewModel` 从 459 行降到 377 行，函数从 41 个降到 19 个，**零调用归零**
（脚本按「排除定义行 / 方法引用 / 注释」重跑过一遍，见提交信息）。

**原始诊断**

> 2026-12-05 更新：`setAutoRefresh` / `setAutoRefreshMinutes` 已随 D1 删除，
> 下面的名单同步移除了这两项。其余未动。

**现象**

`TaskViewModel.kt` 459 行、41 个 `open fun`。逐个 `git grep`（已排除定义行与
`vm::method` 方法引用误报）后零调用的：

```
onWeek  jumpToWeekOfToday  dismissDavMessage  requestCardBind  onCardCookie
rechargeCard  consumeCardPayRequest  onCardPayReturned
refreshPower  rechargePower  consumePowerPayRequest  onPowerPayReturned
consumeCardBindRequest  unbindCard
simulateSsoOffline  testSsoAutoLogin  disableSsoAuto
setAutoRefresh  setAutoRefreshMinutes        ← D1
setOverviewSectionVisible  resetOverview     ← D2
consumeToast  dismissToast
```

**关键：不要整批删。** 这批里至少有四类，修法完全不同：

| 类 | 例子 | 该怎么处理 |
|---|---|---|
| **能力缺失** | `unbindCard` / `simulateSsoOffline` / `testSsoAutoLogin` / `setOverviewSectionVisible` | 接上界面，不是删（D4 / D5 / D2） |
| **已被更好的路取代** | `rechargeCard` / `consumeCardPayRequest` / `onCardPayReturned` / `consumeCardBindRequest` | **删**。充值现在走 `AppEvent.OpenPay`（`CardController.kt:403` → `MainActivity:246`），绑卡走 `container.card.ui.bindRequest` 流（`MainActivity:162`），这两条都不经过 `TaskViewModel` |
| **纯冗余包装** | `dismissDavMessage` / `disableSsoAuto` / `onCardCookie` | **删**。设置页已直连（`SettingsViewModel:136` / `:149`），`MainActivity:178` 直连 `container.campus.onCookie` |
| **旧界面残留** | `onWeek` / `jumpToWeekOfToday` / `onGradeQuery` / `onGradeTerm` 这一族 | **删**。周次改由 `ScheduleViewModel.selectWeek`（`MainActivity:287`），成绩改由 `GradesViewModel`（`:299`） |

删之前先 `grep` 确认一次，别信这份清单的行号。

**顺带**：`UiState` 里 `toast` / `gradeTerm` / `gradeQuery` 三个字段也零消费方 ——
toast 已由 `AppEvents` 通道取代（`MainActivity:232` 消费 `AppEvent.Toast`），
成绩筛选状态迁到了 `GradesViewModel`。这三个字段连同 `consumeToast` /
`dismissToast` / `onGradeQuery` / `onGradeTerm` 一起删。

**影响**
不影响使用，但这是上面 D1/D2/D4/D5 的共同成因：
**一堆「看起来接好了」的转发方法，让「功能是否存在」变得不可 grep**。
这也是本项目最贵的教训之一 —— `CardLoginActivity`、`CardPayWebActivity`、
`recharge` 三次都是「代码齐全、零调用」。

---

## P2

### ~~D7 · `versionName` 与 tag 未对齐~~ **已修复 2026-12-05**

**怎么修的**：在 `9616bf8` 上打了 `v2.1.0`（annotated tag），与
`luolit.versionName=2.1.0` / `versionCode=20100` 同源。2.1.0 确实是一次功能更新
（设置页补齐概览编排 / 自动刷新 / 诊断 / 解绑 / 重试），所以是把 tag 提上去，
不是把版本号降回来。

**以后发版**：`assembleRelease` 会跑 `checkVersionTag`，tag 与 `versionName` 不同源
会直接失败 —— 这是有意的，见 `app/build.gradle.kts:196` 那句注释
（不同源会让用户反复收到同一个更新提示）。

**原始记录**

`gradle.properties`：`luolit.versionName=2.1.0` / `versionCode=20100`；
最新 tag 是 `v2.0.1`（2026-11-24）。

`checkVersionTag`（`build.gradle.kts:21`）只在 `assembleRelease` 时跑，
而且「当前提交没有 tag 就跳过」，所以日常构建不会报。这意味着
**下一次打 release 且 HEAD 恰好带 `v2.0.1` 时会失败**，或者打出一个
版本号与 tag 不同源的包 —— 用户会反复收到同一个更新提示
（`app/build.gradle.kts:196` 那句注释就是在防这个）。

发版前把 tag 打到 `v2.1.0`，或把 `versionName` 降回 `2.0.1`（取决于
2.1.0 是否真的是一次功能更新 —— 从 `33489a4` 这一串看，是）。

### ~~D8 · 诊断页未做~~ **已修复 2026-12-05**

**怎么修的**

设置页新增「诊断」分组页（`SettingsPage.Diagnostic`，垫底 —— 日常用不到，出问题时才找）：

- 状态四行：版本、教务会话、统一身份会话、本机凭证（**只说「有没有」，不出现学号**
  —— 这一页很可能被截图发给别人）。
- 日志三行：「查看最近记录」（sheet 里等宽字体显示最近 200 行、新的在上）、
  「复制全部日志」（整份进剪贴板 + toast）、「清空日志」（`destructive`，
  文案写明「只删记录，不动任何数据」）。
- `DiagnosticController`（`data/settings/`）负责读文件、复制、清空；
  `DiagnosticUiState` 只放界面画得出来的东西 —— `feature` 层不许碰磁盘。

日志本身已经由 `AuthLog` 脱敏（不写密码、不写 cookie 值、学号打码），
所以「整份复制」是安全的：用户把那段文字发给开发者，比让他去装 adb 现实得多。

**原始记录**

`AuthLog.readAll()`（`core/data/.../jw/AuthLog.kt:59`）全仓只有测试在读
（`PowerAlertAndKeepAliveTest.kt:111`）。线上问题只能靠
`adb shell run-as com.luolit.lit cat files/auth-diag.log`。

`ROADMAP.md` M7 表格里标着「**未做**」，这条与文档一致，不算文档失真 ——
记在这里只是为了说明「`AuthLog` 写得很勤，但用户看不到」。

### ~~D9 · `AutoRefreshScheduler` 的注释在说谎~~ **已修复 2026-12-05（随 D1 一起）**

**怎么修的**：`canAutoLoginEdu` 的注释现在写的是「要和
`EduAuthController.canAutoLogin()` 保持一致，散在两处各写一份迟早只在一处生效」，
不再提一个不存在的开关。`setEnabled` / `setMinutes` 的 `target: String` 分派
随 D1 整段删除 —— 调度器现在每轮直接读偏好，没有任何字符串分派。

**原始记录**

```kotlin
// AutoRefreshScheduler.kt:22-27
/**
 * 教务「会话失效了还能不能自己登回来」。
 *
 * 由外面传进来而不是在这里读 `secrets.has(...)`：这个判定要包含用户新加的
 * 自动重登开关，散在四个地方各写一份的话，开关迟早只在一处生效。
 */
private val canAutoLoginEdu: () -> Boolean,
```

那个「用户新加的自动重登开关」已经在 `33489a4` 删掉了，现在判据是本机有没有凭证。
注释留在原地，下一个读它的人会去找一个不存在的开关。

同一文件 `setEnabled` / `setMinutes` 的 `target: String` 靠
`if (target == "card")` 分派，字符串字面量硬编码在四个地方 ——
接 D1 的界面时顺手换成枚举，否则「card」拼错一次就静默走到 edu 分支。

### ~~D10 · `local.properties` 的 lint Error~~ **已在本机修掉 2026-12-05（仓库无需改动）**

```
PropertyEscape: local.properties:2
Windows file separators (`\`) and drive letter separators (':') must be escaped
```

`local.properties` 在 `.gitignore` 里（`.gitignore:9`），`git ls-files` 返回空
—— 没有入库，不影响别人构建。本机已改成转义形式（`sdk.dir=D\:/Software/android-sdk`），
`lintDebug` 随后 0 Error。

**记在这里是为了防止它以后被当成「代码缺陷」反复讨论。**

### ~~D11 · 同一张卡充完第一次，第二次点充值静默失效~~ **已修复 2026-12-05**

**怎么发现的**：上一版这一节把 `payRequest` / `payUrl` 判成「删不删都不影响功能的
冗余状态」。复核时把「谁写、谁清」都查了一遍，发现 `payRequest` 同时扮演门禁：

```kotlin
// CardController.kt:328  充值入口的守卫
if (rechargeJob?.isCompleted == false || _ui.value.payRequest != 0L) return

// CardController.kt:371  下单成功后把闩拨上
payRequest = it.payRequest + 1

// CardController.kt:401  唯一的释放方式 —— 全仓零调用
fun consumePayRequest() = _ui.update { it.copy(payRequest = 0L, payUrl = "") }
```

`reload()` 原样保留它（`:90`），只有 `onCookie()` 里 cookie 变了才清零（`:137`）。
支付页回来时 `MainActivity:234` 只调 `onPayReturned()`，不碰这个闩。

于是**同一进程内充过一次之后，再点充值什么都不发生** —— 不报错、不崩溃、没提示，
要重启应用或重新绑定才恢复。`PowerController:317` 有一模一样的守卫，电费同样中招。

**为什么一直没被发现**：`_ui` 是内存里的 `StateFlow`，**进程重启就清零**。
所以「充完一次 → 关掉支付页 → 再充」必须发生在同一次使用里才撞得上，
而开发者测试时往往每次重启，正好绕开。

**怎么修的**：两个字段连同 `consumePayRequest()` 一起删掉，重入只靠
`rechargeJob?.isCompleted == false`（双击时 job 还在跑，第二次直接被挡）。
支付地址本来就通过 `AppEvent.OpenPay` 传给外壳，`payUrl` 没有任何读者。

**真机验证**（`240705da`）：点充值 → 下单成功（日志 `[CardRecharge] post code=200`）
→ 拉起 `CardPayWebActivity` → 返回 → **再点充值，弹层正常打开**。

### ~~D12 · 自动重登没有节流，成功也可能一天登 96 次~~ **已加固 2026-12-05**

**为什么算缺陷**：熔断（`ssoAutoBlockedReason`）只管「明确的坏消息」（动态码、
密码错）。但还有一条更隐蔽的消耗路径 —— **登录成功、会话却没粘住**：学校那边刚发完
票就把它踢了，于是每 15 分钟的探针各登一次，一天 96 次，每次都真解一遍滑块。
这条路上没有任何坏消息可以触发熔断，而 `FAIL_COOLDOWN_MS` 只管失败，
成功分支反而会把 `ssoAutoLastFailAt` 清零 —— 成功等于解除了冷却。

**怎么加固的**（都不新增开关 —— 上一轮刚删掉两个）：

- `CasAutoAuth.MIN_OK_GAP_MS = 20 分钟`：两次**成功**之间至少隔这么久，
  正常场景（TGC 能活几小时）一次都不受影响；
- `CasAutoAuth.MAX_LOGINS_PER_DAY = 8`：日上限对**所有人**都生效，包括用户点
  「立即重试」—— 那是对学校风控的承诺，不该被一个按钮绕过去；
- 两者都**不写** `ssoAutoBlockedReason`：那个语义是「等用户处理」，
  这两个只是「今天先别试了」，第二天自己恢复；
- 计数在**发起之前**加 —— 撞风控的是「发起」这个动作，失败也算一次。

**可观测**：诊断页新增「自动重登 · 今天 N 次 / 最近 …」一行。
这一行是为了不用 adb 也能回答「为什么又掉线了」。

**实测数据（本机 `auth-diag.log`，2026-12-04 01:00–22:00）**：全程没有一条
`[CasAuto]` 记录。不是因为自动重登被熔断，而是当时**本机没存统一身份凭证** ——
`no-creds` 分支在写日志之前就 return（`CasAutoAuth.kt:104`），所以连痕迹都没有。
表现是探针一直 `card=skip`，而不是 `auto-failed` / `need-2fa`。


---

### ~~D13 · release 包根本起不来：R8 删掉了 Room 的构造器~~ **已修复 2026-12-05**

**怎么发现的**：排查滚动卡顿时要拿 release 包和 debug 包做对照（见下面的
「性能基线」），装上 release 后应用**启动即闪退**，桌面上连界面都出不来。

```
java.lang.RuntimeException: Unable to get provider androidx.startup.InitializationProvider
Caused by: java.lang.RuntimeException: Failed to create an instance of androidx.work.impl.WorkDatabase
```

**根因**：WorkManager 用 `Class.forName(...).newInstance()` **反射**创建 Room
生成的 `WorkDatabase_Impl` —— Java 侧没有任何静态调用点。Room 2.2.5（一个 2020 年的
老版本，经某个依赖传递进来）自带的 consumer rule 是：

```
-keep class * extends androidx.room.RoomDatabase
```

**只保类名，不带构造器**。R8 full mode（AGP 8 默认）于是把那个无人调用的 `<init>()`
当死代码删了 —— `usage.txt` 里能直接看到 `WorkDatabase_Impl` 的构造器被移除。
类名还在、类也在，`Class.forName` 找得到，`newInstance()` 失败。

**为什么一直没暴露**：debug 包不开 R8，所以**只有真机装 release 才会撞上**。
而开发期间一直 `adb install` 的是 `app-debug.apk`。这条和 D5 是同一类问题：
**「代码齐全、manifest 齐全、编译通过、点了没反应」**，只能靠真的装一次 release 才发现。

**怎么修的**（`app/proguard-rules.pro`）：

```
-keep class * extends androidx.room.RoomDatabase { <init>(); }
```

只补构造器，类名保留仍交给 Room 那条规则。

**以后发版必须做的一步**：`assembleRelease` 之后**真的装上启动一次**。
`checkVersionTag` 只校验版本号，`lintVitalRelease` 只做静态检查，
**没有一步会告诉你「release 包起不来」**。

---

### ~~D14 · release 包的桌面小组件永远停在加载占位~~ **已修复 2026-12-05**

**现象**：卡片里没有课程，只有一个转圈的小点。用户描述为「一直在刷新」。

**根因：R8 把 Glance 裁了。** `updateAll` 返回成功、没有任何异常、日志里连一条错误
都没有，但 `provideGlance` **一次都没被调用** —— Glance 用反射装配会话与状态定义，
R8 full mode 把那些类当死代码处理，于是整个渲染入口静默失效。

**怎么定位的**（这一步比修法更值得记）：

1. 先给 `provideContent` 加一行 `[Widget] 渲染 <id> 今天N行`，给刷新入口加
   `[Widget] 已刷新 N 个实例 <ids>`。
2. 装 debug：每次刷新后面都跟着 3 行 `渲染`（`SizeMode.Responsive` 三个尺寸各渲染一次）。
3. 装 release：只有 `已刷新`，**一行 `渲染` 都没有**。
   → 同一个 APK 源码，debug 能渲染、release 不能，只可能是 R8。

**修法**：`app/proguard-rules.pro` 补 `-keep class androidx.glance.** { *; }`。
装上 release 后立刻出现 3 行 `渲染`，桌面卡片完整显示课程名 / 时间 / 教室。

**顺带修掉同一个坑的另一处**：日志里同时有

```
WM-InputMerger: InstantiationException: Class<OverwritingInputMerger> has no zero argument constructor
```

`OverwritingInputMerger` 也是反射创建的，构造器被 R8 删掉，带多个输入的任务
（保活探针）整条跑不起来 —— 同样不崩溃、不提示。补
`-keep class * extends androidx.work.InputMerger { <init>(); }`。

**这是第三次踩同一个坑**（Room 的 `WorkDatabase_Impl`、WorkManager 的
`OverwritingInputMerger`、Glance 整套）。共同点：**框架用反射按类名创建对象，
Java 侧没有静态调用点，R8 就把构造器或整类当死代码删掉，而 debug 包不开 R8。**
所以「`assembleRelease` 成功」从来不等于「release 包能用」，**必须装上跑一遍**。

**另外两件不是代码问题的事，记下来免得下次又查一遍**：

- **应用被系统停用**（`force-stop`，HyperOS 的「清理后台」会做）时，provider 收不到
  广播，卡片同样停在 `initialLayout`。系统日志是
  `AppWidgetServiceImpl: Package: com.luolit.lite has been forceStopp, but widgets not
  updated to mask view`。**打开一次应用就恢复**，看 `[Widget] 渲染` 有没有出现即可区分。
- 反复重装会让 launcher 里的实例换 id（`49 → 51 → 52 → 53 → 55`，同一个 launcher item
  `id=793`）。这不是代码问题，但会让「到底更新到哪个实例」变得难以判断，
  排查时先 `dumpsys appwidget` 对一下 id。

**渲染路径也补了兜底**：`WidgetRows.load` / `WidgetColors.of` 各自 `runCatching`，
失败降级成「无课」卡片并记 `[Widget] …失败：<异常>`。以前整条 `refresh` 包在
`runCatching` 里，异常被吞掉 —— 桌面上是空白，日志里一个字都没有。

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
   （12ms vs 5ms）。所以 2026-12-05 加了「液态玻璃」总开关（`PreferenceStore.glassEffect`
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

---

## 第二轮排查（2026-12-05，已全部修复）

第一轮是「从缺陷现象倒查代码」。这一轮反过来：**从接口和偏好两端正查「谁调用我」**。
方法是把每个 `*Actions` 接口的方法、每个 `PreferenceStore` 的键、每个 `fun` 的引用数
全列一遍，再排除 `override` / `@Preview` / `@JavascriptInterface` / 反射入口四类误报。
结果：`BathActions` 7 个、`CheckinActions` 5 个全部接好；`SettingsActions` 52 个里 4 个悬空，
其中 2 个是用户能撞上的。

### ~~D15 · 「从网盘取回」永远无法完成（导入确认弹层在迁移时丢了）【P0】~~ **已修复 2026-12-05**

**现象**：设置 → 网盘同步 → 点「从网盘取回」→ 下载成功、提示「已准备好导入」，
然后**界面上没有任何按钮能让它生效**。数据不落盘，用户以为取回了，其实什么都没变。

**证据**（三个点连起来才是结论）：

```
$ git grep -n "pendingImport = " -- app/src/main
DavController.kt:214:                pendingImport = plan,          ← download() 无条件挂上
DavController.kt:299:        _ui.update { it.copy(pendingImport = plan) }

$ git grep -n "confirmImport" -- app/src/main
SettingsUiState.kt:286:    fun davConfirmImport()              ← 接口声明
SettingsViewModel.kt:202: override fun davConfirmImport() = container.dav.confirmImport()
SettingsScreen.kt:929:    override fun davConfirmImport() = Unit   ← 预览的空实现
DavController.kt:223:     fun confirmImport() { ... }           ← 真身

$ grep -rn "actions::davConfirmImport" app/src/main     → 无
$ grep -rn "actions::davCancelImport"  app/src/main     → 无
```

**没有一个调用点。** `pendingImport` 只由 `download()` / `confirmImport()` /
`cancelPendingImport()` 三处改动，后两处零调用，所以这个状态一旦挂上，
只能等下一次下载或进程重启。

**这是迁移丢的，和 D1 同一个坏法。** Web 界面时代（`73a7f30`）确认弹层是有的：

```
73a7f30:app/.../ui/SettingsScreen.kt:636:
    ImportConfirmDialog(plan = plan, onConfirm = { vm.davConfirmImport() },
                                        onDismiss = { vm.davCancelImport() })
73a7f30:app/.../ui/DavSetupScreen.kt:118:
    onConfirm = { vm.davConfirmImport() }
```

迁到原生设置页（`fbf3386`）时，接口和 ViewModel 实现都搬过去了，
**弹层本身没搬**（`grep -rn ImportConfirmDialog` 现在为空）。于是留下三个
「看起来接好了」的空壳：接口方法、ViewModel 实现、预览空实现。

**界面文案已经在骗人**（比功能缺失更糟 —— 用户会以为自己漏点了什么）：

```
SettingsMapper.kt:932  subtitle = "取回后要确认才会覆盖本机数据"
SettingsMapper.kt:938  footer   = "云端那份已下载，确认后才会覆盖本机数据与设置。"
```

**修法**：`dav.pendingImport != null` 时弹一次确认（复用 `MochiConfirmationDialog`，
和「解绑校园卡」「完全退出」同一个形态），文案要写清「会覆盖课表、手动考试、校园卡余额
与外观设置」；取消走 `cancelPendingImport()`。也可以在网盘组里加一行
「确认导入 · 覆盖本机数据」，pendingImport 为空时不出现 —— 后者不打断操作，更像这个
App 的其他设置项，但容易再次被漏掉，**推荐弹层**。

**验证**：两台设备各存一份不同数据 → A 上传 → B 改数据 → B 取回 → 出现确认 →
点确认 → B 的课表变成 A 的；再点一次取回 → 点取消 → B 的数据不动。

**怎么修的**（弹层方案）：

- `DavUiState.pendingImportMessage` 算弹层正文：先用 `SyncMerge.freshnessLabel`
  说「云端数据 X，比本机新/旧」，再按 `overwritesData` / `overwritesPrefs` 分开说会覆盖什么
  —— 本机空着时说「直接写入」，不提「覆盖」。
- `SettingsScreen` 在 Scaffold 层加一个 `MochiConfirmationDialog`（`visible = pendingImport != null`），
  确认走 `actions.davConfirmImport()`，取消走 `davCancelImport()`。放在 Scaffold 层是为了
  首页和二级页都能弹。
- `download()` 顺手补了 `SyncMerge` 规则 1：**本机没有可覆盖的东西时直接导入，不弹**。
  那条规则在注释里写了一个月，代码一直是无条件挂 `pendingImport`。

**真机验证**（240705da，用本地假 WebDAV + `adb reverse` 跑通整条链路）：

```
点「从网盘取回」→ 弹层：导入网盘数据？
  云端数据 11月15日 06:13，比本机旧（本机 12月5日 13:38）。会覆盖本机的外观与提醒设置。
点「取消」→ 提示「已取消导入，本机数据未改动」，themeMode 仍是 System
再取回 → 点「导入」→ themeMode 变 Dark、resolvedDark 变 dark、提示「已导入 · 外观与页面设置」
```

（过程中又撞出 **D20**，见文末。）

**守卫**：`SettingsActionsWiringTest` —— 反射式解析 `SettingsActions` 的每个方法，
扫 `feature/settings/` 下的源码，**先把 `object PreviewActions` 整块剥掉**再判断有没有调用点。
验证过会红两次：第一次被预览空实现骗过（所以必须剥），补上剥离后立刻抓到 `davDismissMessage`。

### ~~D16 · 提醒健康只诊断、不给出口【P1】~~ **已修复 2026-12-05**

设置 → 提醒 的页脚会说「还差通知权限、电池优化白名单、精确闹钟，提醒可能不响」，
但**没有任何一行能跳到对应系统页面**。而跳转的 Intent 早就写好了：

```
$ grep -rn "notificationSettingsIntent\|ignoreBatteryOptimizationIntent\|\
batteryOptimizationListIntent\|exactAlarmSettingsIntent" -- app/src/main
BackgroundHealth.kt:42 / :51 / :56 / :59     ← 四个工厂，全仓零调用
```

四个都带 Android 版本分支（`O` 以下退到应用详情、`S` 以下退到列表页），写得很完整，
就是没人调。用户被准确诊断出问题，然后拿不到修的办法 —— 这一条和 D5（自动重登诊断悬空）
是同一种「诊断齐全、动作缺失」。

**修法**：页脚改成可点的行（`SettingsRowUi.Action`），缺哪项就出现哪一行，
`onClick` 直接 `context.startActivity(BackgroundHealth.xxxIntent(context))`。
Intent 工厂放在 `notify/` 里没问题，但 `feature/` 不许 import `app.data`，
所以要么由 `SettingsActions` 转一手，要么把工厂搬到能看见的地方。

**怎么修的**：走 `SettingsActions` 转一手，加三个方法
（`openNotificationSettings` / `openBatterySettings` / `openExactAlarmSettings`），
实现放在 `NotifyController` —— 那里本来就有 `store.appContext`，也已经有 `events` 可以报错：

```kotlin
private fun openSystem(intent: Intent, what: String) {
    val started = runCatching {
        store.appContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    if (!started) events.toast("这台设备打不开${what}设置页，请到系统设置里手动改")
}
```

启动失败要**说出来**，不能静默 —— 静默失败正是这条缺陷原本的形态。

`SettingsMapper` 里三行按缺失项出现，前提是 `notify.anyReminderOn()`：没开提醒时
摆「去开权限」是白费功夫。页脚也补了一句「点上面的行可以直接去改」。

**顺带接上了 `refreshNotifyHealth`**：它原本被 D18 判成冗余，其实不是 —— 用户从系统设置页
回来时，页脚还写着「还差通知权限」就是新的谎话。`SettingsScaffold` 里
`LifecycleEventEffect(ON_RESUME) { actions.refreshNotifyHealth() }`，首次进入也会触发一次，
正好把冷启动后的状态对平。

**真机验证**（240705da）：

```
pm revoke ... POST_NOTIFICATIONS
→ 提醒组出现「去开通知权限 / 没有它，提醒一条都发不出来」
→ 点它 → topResumedActivity = Settings$AppNotificationSettingsActivity
→ 在那边打开「允许通知」→ 返回
→ 行消失，页脚变成「系统限制都已放开，提醒能按时响。」
```

**测试**：`SettingsMapperTest` 三条 —— 缺哪项给哪项、齐全时不给多余出口、
一个提醒都没开时连出口也不出现。

### ~~D17 · `themeLight` / `themeDark` 是死键，README 承诺了一个不存在的功能【P2】~~ **已修复 2026-12-05**

`README.md:86` 写着：

> **主题**：浅色 / 深色 / 跟随系统三档；跟随系统时可分别指定浅色用哪套主题、深色用哪套

实际上 `ThemeMode` 只有三个值，`AppearanceController` 只读 `themeMode` 与系统深浅：

```
$ grep -rn "\bthemeLight\b\|\bthemeDark\b" -- app/src/main core/*/src/main
SyncPayload.kt:106/107   ← 同步包字段
SyncPayload.kt:118       ← 参与 isEmpty 判定
PreferenceStore.kt:64/68 / :300/301 / :319/320   ← 定义、导出、导入
```

**渲染层一次都没读过。** 这两个键读写正常、还进同步包 —— 正好是
`PreferenceStore.dynamicColor` 注释里写的那个特征（「存着但拨了不会变」）。
2026-12-04 按这条约定清掉了七个同类键，这两个漏了。

**修法**：要么补功能，要么删键 + 改 README。倾向**删** —— Mochi 只有一套主题，
「浅色用哪套、深色用哪套」在现在的设计里没有落脚点。删的时候保留 import 的兼容分支
（旧同步包会带这两个字段，`ignoreUnknownKeys` 能跳过，但显式忽略更清楚）。

**怎么修的**：删干净，不留兼容分支 —— `SyncBundle` 的 `Json` 已经是
`ignoreUnknownKeys = true`，旧包带这两个字段会被直接跳过，显式写一段忽略反而多一处要维护。
改动落在 `PreferenceStore`（两个属性 + 两个常量 + 导出 + 导入）、`SyncPrefs`（两个字段 +
`isEmpty` 的列表）、`DavStoreTest` 的往返用例、`README.md` 的主题那行、`ARCHITECTURE.md`
的偏好表。`dynamicColor` 的注释里补了一句：这两个键是同一特征的漏网之鱼。

### ~~D18 · 迁移后残留的零调用包装（D6 的同形复发）【P2】~~ **已修复 2026-12-05**

第一轮 D6 清过一次，之后又长出四个：

| 位置 | 方法 | 说明 |
|---|---|---|
| `TaskViewModel.kt:221/227/245/247` | `requestDavImport` / `cancelDavImport` / `davConfirmImport` / `davCancelImport` | D6 删过 DAV 包装，这四个还在（或又加回来）。设置页早就直连 `container.dav` |
| `AppearanceController.kt:91` | `toggleDark` | 外观页只有三档模式选择，没有开关 |
| `SettingsUiState.kt:254` | `refreshNotifyHealth` | `NotifyController.read()` 每次读盘都重新 `BackgroundHealth.check()`，不需要外部触发 |
| `XsfwService.kt:375` | `submitSign` | 转发给 `submitSignWithCookie(...).first`，**丢掉刷新后的 cookie**。签到后要立刻读状态做验证，用它会拿到旧会话 —— 不是无害的死代码，是个陷阱 |

**判断标准不变**：先分清「能力缺失 / 已被取代 / 纯冗余 / 旧界面残留」，
只有后三类才删。这四条都属于「已被取代」。

**怎么修的**（逐条重新判过一次，有一条改判）：

| 方法 | 判定 | 处理 |
|---|---|---|
| `TaskViewModel.requestDavImport` / `cancelDavImport` | 旧界面残留 | 删，连带 `Phase.DavSetup` 整个枚举值与 `enterDavSetup` / `leaveDavSetup` |
| `TaskViewModel.davConfirmImport` / `davCancelImport` | 已被取代 | 删（设置页直连 `container.dav`） |
| `AppearanceController.toggleDark` | 纯冗余 | 删，连带只被它调用的 `setDark` |
| `XsfwService.submitSign` | 陷阱 | 删，并在 `submitSignWithCookie` 的注释里写明「不要再加只返回结果的版本」 |
| `SettingsUiState.refreshNotifyHealth` | **改判：能力缺失** | 保留，接上 `ON_RESUME`（见 D16） |

`Phase.DavSetup` 值得单独说：它从 Mochi 界面落地起**没有任何页面渲染它**
（`MainActivity` 只在判断 `Phase.Loading` 时用到 Phase，`NativeApp` 根本不接这个参数）。
也就是说「未登录首屏的从网盘恢复页」在迁移时就没了，留下一个进得去、看不见的阶段。
设置 → 网盘同步 已经覆盖同样的操作，所以整条路径删掉，而不是补一个页面。

`DavSetupFlowTest` 也跟着重写：原来三条用例里有两条在测已经删除的流程，
现在测的是「确认后进只读 / 取消不写盘 / 有数据的设备导入后仍是只读」。

### 顺带量到的结构性数字（不是缺陷，但值得知道）

| 项 | 数字 | 问题 |
|---|---|---|
| `MainActivity.kt` | 428 行、**4 个 `fun`** | 一个 composable 里 8 个 ViewModel、16 条 `collectAsState`、5 个 launcher。每加一个页面都要改它，且改错了没有测试能拦 |
| `SettingsMapper.kt` | 1048 行、20 个 `fun` | 加一行设置要在千行文件里找位置。`SettingsMapperTest` 只守副标题长度 |
| `OverviewScreen.kt` | 1324 行、23 个 composable | 一屏之内 23 个私有 composable，改一处要滑很久 |
| `WidgetRows.kt` | 直接在原始 JSON 上遍历周/课 | 绕过 `core:model` 的 `Snapshot`，**同一条「哪天有课」的规则两份实现**（`WidgetRows:395` vs `Snapshot:55`）。字段一变就会改一处漏一处，和当年 `CoursePalette` 两份色号算法同形 |
| `login/*.kt` 四个 WebView Activity | `applyBarAppearance` / `applyInsets` / `dp` / `maybeFillCas` 各复制一份 | 约 200 行重复，没有公共基类 |
| `CardController` / `PowerController` | `adoptInfo` / `applyProbeResult` / `canRecharge` / `fetch` 各一份 | 校园卡与电费的 SSO 探测逻辑高度对称，改一处要记得改另一处 |
| `OverviewLogic.kt` | 9 个函数生产代码零引用、只有测试在调 | `progressLabel` / `hourMarks` / `timeSlotsOf` / `isCollapsedAt` / `dayBoundsOf` / `termKey` / `termDisplay` / `mergeTerms` / `autoScale`。**测试在守已经不被界面使用的实现**，全绿给的是假安全感 |



---

### D19 · 网盘「应用密码」只能存下最后一个字符（用户报「密码保存不了」）**已修复 2026-12-05**

**现象**：设置 → 网盘同步 → 服务器与账号，把坚果云应用密码输进去，界面毫无反应；
填完点「测试连接」永远 401。用户的原话是「应用密码无法保存」。

**根因：受控输入框的 `value` 写成了字面量。**

```kotlin
// SettingsScreen.kt:317（修复前）
MochiListTextFieldRow(
    value = "",                        // ← 常量
    onValueChange = actions::setDavPassword,
    secure = true,
)
```

`MochiListTextFieldRow` 把 `value` 直接交给 `BasicTextField`（`MochiTextField.kt:363`），
是**受控**组件：敲一个字符 → `onValueChange("a")` → 父级把 `value` 重新传回 `""`
→ 输入缓冲区被重置。于是界面上连圆点都不出现，`davPassword` 里只有**最后那一个字符**。

更麻烦的是它**有时看起来是对的**：如果连续敲键之间没有发生重组（`_ui` 更新后状态相等，
`StateFlow` 会去重），缓冲区能自己攒着；一旦有任何别的重组（消息变化、`hasPassword` 翻转、
sheet 动画），已经输入的内容被清回空。所以「偶尔能存对、多数时候不对」。

**为什么写了 `value = ""`**：注释写的是「密码永远不回显，只有 placeholder 提示已保存」。
但「不回显」要的是**关掉弹层后不留在屏幕上**，不是「输入时看不见自己打的字」。
同一个文件上方 20 行的「昵称」sheet 就是正确写法（`var draft by remember`）。

**怎么修的**

1. sheet 里放草稿 `var davPassDraft by remember { mutableStateOf("") }`，字段绑草稿，
   `onValueChange` 同时更新草稿与 `actions.setDavPassword`。关掉 sheet 草稿随 composition
   丢弃，屏幕上不留明文。
2. `DavController.setPassword` 现在会**说出失败**：`SyncSecret` 有意把加密失败降级成空串
   （为了不把设置页打崩），代价是「输了密码但没存上」和「没输」长得一模一样。
   现在输入非空而 `davHasPassword` 仍为 false 时，`message` 写「本机密钥库不可用」。

**真机验证**（`240705da`，debug 包 + `run-as`）：

```
输入 testpass9（9 字符）
→ 界面显示 •••••••••（9 个圆点，以前一个都不出现）
→ shared_prefs: <string name="davPassword">UABKbGeWqcAJommXYT11xImNRzTGvqsyvQh7nZIKxAJEU4CxDQ==</string>
→ 网盘分组页脚从「还没填服务器与账号密码」变成「密码加密存在本机」
→ 输入 x 再退格 → davPassword 变空串
```

顺带证明了 **Keystore 加密在这台设备上是好的** —— 之前只有一条 Robolectric 测试覆盖
加密，而它 `assumeTrue(SyncSecret.available())` 在 Robolectric 下永远跳过，等于从未被执行。

**守卫**：`MochiUiConventionTest.输入框的 value 不许是字面量` —— 扫源码，
凡是 `MochiTextField(` / `MochiListTextFieldRow(` 后面 12 行内出现 `value = "` 就红。
验证过它会红：把修复改回 `value = ""` 跑一次，`3 tests completed, 1 failed`。

---

### D20 · 点「导入」之后界面说「已取消导入」（Mochi 对话框的 dismiss 语义）**已修复 2026-12-05**

修 D15 时在真机上撞到的，是那个弹层带出来的新问题。

**现象**：点「导入」，数据确实进去了（主题从「跟随系统」变成「深色」，
`themeMode` 落盘为 `Dark`），但「测试连接」下面那行提示写的是
**「已取消导入，本机数据未改动」** —— 数据进了、界面说没进。

**成因**：Mochi 的对话框注释写得很清楚（`MochiDialog.kt:181`）：

> 点任何一个按钮：**先执行它的 onClick，再调 `onDismissRequest`**。

而弹层的 `onDismissRequest` 接的是「取消」（因为点外面 / 返回键都要能取消）。
于是点「导入」的执行顺序是：

```
onClick        → confirmImport()  → 写盘、message = "已导入 · …"
onDismissRequest → cancelPendingImport() → message = "已取消导入，本机数据未改动"
```

**修法**：让 `cancelPendingImport()` 幂等 —— `pendingImport` 已经为空时什么都不做。
它本来就该是这个语义（没有待确认的导入，谈何取消）。

**守卫**：`DavSetupFlowTest.确认之后再收到取消不会把消息改回去` —— 模拟
「确认完再来一次 dismiss」，断言消息仍是「已导入」。

**这一条值得单独记的原因**：它不是「代码写错」，而是**框架语义与调用方假设不一致**，
而且只在真机上、只在「确认」这一条路径上出现。单测里如果只断言数据落盘，
这个 bug 会完整地活下来。

---

## 明确不是缺陷的（防止重复误判）

这几条看代码很像缺陷，实际已经通了。写下来免得下次又怀疑一遍：

**充值与绑卡是通的，只是不走 `TaskViewModel`。**

> **更正（2026-12-05）**：下面这段原先写「`payRequest` / `payUrl` 是冗余状态，
> 删不删都不影响功能」—— **错了**。那一对字段是个真 bug 的成因，见下面 **D11**。
> 链路本身（`recharge` → `OpenPay` → `CardPayWebActivity`）确实是通的，
> 这一点没变；错的是「字段没人读所以无害」这个推论。

实际链路是：

```
用户点充值 → 弹层 → container.card.recharge(amount)     (MainActivity:361)
         → CardController.recharge 拿到 payUrl
         → events.emit(AppEvent.OpenPay(url, "card"))    (CardController.kt:403)
         → MainActivity:246 收事件 → payLauncher 拉起 CardPayWebActivity
```

真正的通道是 `AppEvent`。**但「字段没人读」不等于「字段无害」** ——
`payRequest` 被 `recharge()` 当门禁读，而它的清零方零调用，于是这个字段
在「没人读」和「挡住第二次充值」之间同时成立。判据要问「谁**写**它、谁**清**它」，
不是只问「谁读它」。

同理绑卡：`bindRequest` 由 `MainActivity:162` 订阅，
`onBindCard = container.card::requestBind`（`:135`）→ 拉起 `CardLoginActivity`（`:194`）。

**保活是独立链路，不属于 D1。**
`keepAliveOn` 有界面（`notify-keepalive`）、有 `KeepAliveScheduler` 全套、
有 `KeepAliveProbeJob` 看门狗。它和 `AutoRefreshScheduler` 只共用
「`checkDue` 里顺手 `KeepAliveScheduler.sync` 一下」这一根线（`:75`）。

**`reloadSnapshotFromStore` 不是死代码。**
它作为 `vm::reloadSnapshotFromStore` 传给 `StoreGradesRepository`（`MainActivity:89`），
是回调，不是直接调用。**方法引用不算零调用** —— 这条是统计脚本最爱出错的地方。