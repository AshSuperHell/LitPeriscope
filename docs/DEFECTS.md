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

## 同步与考试：2026-12-10 一并修掉的五处

这一轮是**同一个用户场景逼出来的**：云端 4 场考试、本机 5 场，点「从网盘取回」
只得到「云端与本机一致」。顺着这条线索查出五个互相独立、但都表现为
「不报错、只是说了假话或丢了数据」的缺陷。

### S1（P0）拿「打包结果」跟云端比，必然相等

`DavController.uploadBody` 判断「云端与本机一致」时，比的是 `buildLocalBundle()`
的产物。而该函数有一条「本机没有考试就把云端那份抄进来」的兜底（防止空包冲掉云端）。
于是本机 0 场 + 云端 4 场 → 包里被抄进 4 场 → 跟云端比 → 必然相等。

**为什么危险**：那 4 场永远下不来，界面还说「一致」。
**判据**：比较必须用**本机真实数据**（`store.readManualExams()`），不能用待上传的包。

### S2（P0）`sameContent` 按勾选项比较，没勾就整个跳过

```kotlin
if (SyncItem.EXAMS in scope && !sameExams(...)) return false
```

没勾「手动考试」时考试根本不参与比较，只要设置相同就返回 true。
本机 5 场、云端 4 场也判「一致」。

**修法**：勾选项只决定「写什么」（`writeIncoming`），不决定「比什么」。
真没勾的差异用 `SyncMerge.skippedDifferences` 单独报一句「这次不处理」。

### S3（P0）一个都没勾时，取回永远说「一致」

两个 `if` 都不进 → `sameContent` 恒为 true。上传那条路有
`if (scope.isEmpty()) return fail(...)` 挡着，取回没有。不对称。

**修法**：`download()` 在**进入协程之前**就拦掉（纯本地判断，不该等网络排队）。

### S4（P0）没勾某项时，上传会把它写空

`buildLocalBundle` 里 `exams = if (EXAMS in scope) local else emptyList()`，
而上传是**整包覆盖**。取消勾选「手动考试」→ 改个主题触发自动上传 → 云端考试全没了。
设置同理。

**修法**：没勾的项**原样沿用云端那份**，绝不写空。

### S5（P1）自动上传完全不可见

`uploadBody` 成功会写 `dav.message`，但那个字段**只在设置页的 WebDAV 分组里渲染**。
用户在考试页新建考试，屏幕上什么都不发生，云端已经被改了。

**修法**：新增 `AppEvent.SyncToast`，自动上传成功发一句「已自动同步到网盘 · N 场手动考试」；
外壳侧 20 秒内同文案只播一次（自动上传跟着改设置走，连续调几次会连弹）。

### 顺带修的接线问题

- 考试保存走 `uploadIfConfigured()`（**立即传**），其它 8 个触发点都是
  `scheduleAutoUpload()` 的 1.5 秒防抖 —— 连点两次保存就是两次整包上传。已统一。
- 校园卡 / 电费 / 澡堂 / 查寝四个触发点**传的是空内容**（这些数据不在同步包里），
  只会刷新 `at`、换一个新哈希，双设备下制造假冲突。已摘掉。

### 考试时间重叠：此前完全没有检查

`ManualExam.sameSlot` 只认「开始时刻完全相同」，09:00 与 09:30 不算同一场。
所以 09:00–11:00 与 09:30–11:30 会并排留着，概览的「下一场考试」按开始时间排，
用户可能跑去错的那场。

**修法**：`ManualExam.overlaps` / `overlapsIn`。
- 保存时查（`ExamController.save`），**只提示不阻止** —— 期中与期末可能真排在一起
- 导入后查（`writeIncoming`），因为并集可能把两台设备的记录拼成新重叠
- 时间待定（开始或结束为空）的考试不参与判断
- 排除自己时只按「非空且相同」的 id 排除：`id` 为空的记录不能因为都是空串就被当成同一条

### 同 id 内容不同时静默取本机

`unionExams` 是 `(local + remote).filter { seen.add(examKey) }`，本机在前，
同 id 的云端那条被丢。取舍是对的（一个 id 只能是同一场考试的两个版本），
但完全无声 —— 用户在另一台设备上改了时间，同步过来发现还是旧时间，找不到任何线索。

**修法**：`SyncMerge.conflictingDuplicates` 报出被丢的场数，导入提示里说
「N 场与云端同 id，已保留本机版本」。

### S6（P1）只按 id 去重，同一场考试显示成两条

真机截图：两条 `XXX`，同课程、12月21日、08:00–09:40、考场待定，一模一样。
原因：`examKey` 有 id 就用 id，而两台设备各敲一条时 id 各自生成、互不相同，
于是被当成两场。

**为什么这条最刺眼**：用户看到的是「我明明只录了一场，怎么变成两场」——
比任何报错都更破坏对同步的信任。

**修法**（三道，缺一不可）：
- `SyncMerge.contentKey`：不看 id，只看用户能看见的字段（含 `note`，
  所以期中与期末仍算两场）
- `unionExams` 与 `sameExams` 都加「内容集合相同」这一道
- `Store.readManualExams` 读时也去重 —— 存量数据修不好，用户会一直看到那两条
- `ExamController.save` 保存时合并同内容记录，提示「已合并重复的同一场考试」

### 验收

| 测试 | 守什么 |
|---|---|
| `ManualExamOverlapTest`（9 条） | 区间重叠、首尾相接不算、待定不参与、id 为空不能误判成自己 |
| `SyncConsistencyTest`（15 条） | 没勾项的差异要能报出来、同 id 冲突可见、内容相同要合并成一条 |
| `DavScopeBoundaryTest`（5 条） | 一个没勾要报错、导入后重叠要报出、内存流要跟着更新 |
| `DavRemoteImportTest`（3 条） | 云端 4 场本机 0 场要真落盘、提示要报场数、没勾要说明 |
| `ExamDuplicateTest`（5 条） | 存量重复读时合并、备注不同不算重复、保存时合并 |
| `EventConsumerTest`（新增 1 条） | `SyncToast` 必须有消费方 |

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
