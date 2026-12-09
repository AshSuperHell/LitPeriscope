# 洛理Lite 缺陷与遗留

> 更新于 2026-12-09。这份文档只记**现在不对的东西**：未修的缺陷、结构性问题、排查时踩过的坑。
>
> - 已修缺陷 D1–D26 → [`HISTORY.md`](HISTORY.md)
> - 性能基线与测法 → [`PERFORMANCE.md`](PERFORMANCE.md)
> - 以后想做什么 → [`ROADMAP.md`](ROADMAP.md)
> - 分层与机制 → [`ARCHITECTURE.md`](ARCHITECTURE.md)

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

暂无未修条目。原先的 U1–U5、U7 已全部清掉：U1/U2/U3/U4 是结构拆分（D22–D25），
U7 是改名迁移（D26），U5 复核后判定不是缺陷（见下方「明确不是缺陷的」）。
完整修复索引见 [`HISTORY.md`](HISTORY.md)。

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
有 15 分钟 `KeepAliveProbeJob` 周期探针。它和 `AutoRefreshScheduler` 只共用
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

**`CardController` / `PowerController` 长得像，但不是待合并的重复。**
两边的 `fetch` / `adoptInfo` / `applyProbeResult` / `canRecharge` 各自独立，因为状态机与
换票路径都不同：校园卡走 `CasSso.obtainSessionWeb`（TGC）再 `ecardOrThrow`，电费走
`ZhydWebSession.obtain`；`Skipped` 对电费不判死。真正同源的「自动重登结果 → 异常 / 文案」
已经收在 `data/campus/SsoRenew.kt`。强行把两条 fetch 合成一个抽象，会变成一串按类型分支的 if，
比现在两份直白的实现更难维护。

**`OverviewLayout.parse` 里的 `LEGACY_POWER_NAME` 不是死常量。**
它只被旧偏好触发（`Grades` → `Power`），正常读写路径不再出现；删掉它，老用户的排布会在升级后
悄悄重置。由 `OverviewLayoutTest` 的「旧偏好里的 Grades 迁成 Power」守着。
