# 任务日程

> 一句话：这是一个**按天排的事情清单**。排期决定「哪天生效、几点到几点」，执行只负责「今天做没做」。

这份文档记录产品的完整意图、当前实现到哪一步、以及剩下的部分按什么顺序做。
**它不是使用说明**；用户可见的功能说明在 [`../README.md`](../README.md)。

## 1. 边界

### 1.1 它是什么

- 一个任务有**一段日期范围**（可以是一天），范围内每天各算一次。
- 每天可以**单独勾完成**，勾选状态按天记。
- 一个任务可以有**统一时段**（08:00–09:00），也允许**某一天单独改时段**。
- 排期图上按类型分轨，横轴是日期，纵轴是时间。

### 1.2 它明确不是什么

| 不做 | 为什么 |
|---|---|
| 日历替代品 | 没有「邀请、共享、外部日历同步」 |
| 闹钟 / 提醒 | 目前不接通知；要做时单独一轮 |
| 重复规则（每天 / 每周一三五） | 用「日期范围 + 单日开关」表达，够用且可见 |
| 子任务 / 依赖关系 | 会把这页变成项目管理工具 |

## 2. 两个模式

右上角一个切换控件，两个模式共用同一份数据，只是权限不同。

| 能力 | 排期模式 | 执行模式 |
|---|---|---|
| 看当天任务列表 | ✅ | ✅ |
| 勾完成 / 取消 | ❌ | ✅ |
| 新建 / 编辑 / 删除任务 | ✅ | ❌ |
| 改日期范围、改时段 | ✅ | ❌ |
| 打开跳转目标 | ❌ | ✅ |
| 排期图 | 可拖、可缩放、可点日期进编辑 | 只读，点日期只切换查看 |

- 选择结果持久化到偏好，下次打开保持上次模式。
- **默认进入执行模式**：日常最高频的动作是打卡，不是编辑。

## 3. 数据模型

### 3.1 现在的字段

`app/src/main/java/com/luolit/app/model/ScheduledTask.kt`：

| 字段 | 含义 | 局限 |
|---|---|---|
| `id` | UUID | — |
| `name` | 名称 | — |
| `startDay` / `endDay` | 生效日期区间（epochDay，含两端） | **只能连续**，不能跳天 |
| `time` | 单个时间点 `HH:mm`，空 = 全天 | **没有结束时间**，排期图只能画成一条细线 |
| `category` | 类型，自由文本 | 已有类型靠编辑页的 chip 提示，没有正式选择器 |
| `note` | 备注 | — |
| `target` / `targetIsApp` | 跳转目标：网址或应用包名 | **包名靠手输**，容易错 |
| `completedDays` | 已完成的日期集合 | 与「排除日」是两个概念，别混 |

存储：`app/src/main/java/com/luolit/app/data/campus/TaskScheduleController.kt`，
独立的 SharedPreferences 文件 `task_schedule`，内容是整份 JSON 列表。

### 3.2 目标模型

```text
ScheduledTask
├── 基本：id / name / category / note / target / targetIsApp
├── 日期
│   ├── startDay..endDay        连续范围
│   └── excludedDays            范围内「这天不做」的天
├── 时段
│   ├── defaultStart / defaultEnd   统一时段，空 = 全天
│   └── dayTimes: Map<day, Slot>    单日覆盖
└── 完成
    └── completedDays           逐日打卡
```

三个决定点：

1. **日期用「范围 + 排除」还是「显式集合」**
   - 范围 + 排除：连续 100 天只存 2 个数；跳一天存 1 个数。**推荐**。
   - 显式集合：滑选结果直接落地，表达简单，但「整整一个学期」要存上百个数。
   - 结论：用范围 + 排除；只在「范围里一个都不剩」时才退化成空任务。

2. **单日覆盖的优先级**
   - 默认用统一时段；某天改过就用那天的。
   - 改统一时段时**不清理**已有覆盖（覆盖是用户明确改过的，不该被顺手抹掉）。
   - 覆盖只在范围内有效；改范围时范围外的覆盖一并丢弃。

3. **跨天时段**
   - `22:00–02:00` 是否允许？如果允许，`end < start` 表示跨到次日，排期图要把卡片拆成两段画。
   - 第一版**允许录入但排期图只画到 24:00 截断**，规则写清楚，不做拆段。

### 3.3 迁移

当前 `time` 是单值。改成起止后：

- 旧数据 `time` 非空 → 当作 `defaultStart`，`defaultEnd` 留空（渲染成「起点」而不是时长）。
- 旧数据 `time` 为空 → 仍为全天。
- 这份数据只在调试包上出现过，迁移逻辑写一版即可，不做多级兼容。

## 4. 排期图

### 4.1 现在怎么画

`app/src/main/java/com/luolit/app/feature/tasks/TimelineLayout.kt` 负责算位置，
`app/src/main/java/com/luolit/app/feature/tasks/TaskTimeline.kt` 负责画与手势。

- **横轴**：日期列，列宽 = `图宽 / 7 × 缩放`，缩放上限 5 倍（再大只放大纵轴）。
- **纵轴**：每个类型一条轨道。轨道内**未定时任务**排在最上面，**定时任务**按分钟线性铺在一条 `28 × 缩放` 高的时间带里。
- **条**：固定高度（`13 + 缩放`），横向从 `startDay` 画到 `endDay`，所以它表达的是「哪几天有」，不表达「每天几点到几点」。
- **已完成**：在同一条里把对应日期涂深。
- **手势**：双指缩放、横向拖日期、在左轴区域纵向拖轨道。

### 4.2 现在的问题

| 问题 | 原因 | 结论 |
|---|---|---|
| 小条把文字压没了 | 条宽不足 45dp 时直接不画字；够宽也只给单行 + 省略号 | 见 4.3 |
| 纵轴只有「定位」，没有「时长」 | 定时任务只按开始分钟摆位置，条高是常量 | 见 4.3 |
| 轨道用全部任务建 | 只在半年后有任务的类型，看本周时也占一条空轨 | 按可见日期过滤后再建轨道 |

### 4.3 目标：二维卡片，窄屏降级

用户要的是「纵轴能看出时间范围」。做法：

- **卡片高度 = 时段长度 / 24h × 轨道时间带高度**，最小高度设下限（例如 14dp），否则 10 分钟的卡片点不到。
- **文字策略**（这条要写死，别再靠感觉）：
  1. 卡片够高够宽 → 两行：名称 + 时段；
  2. 只够一行 → 只画名称，不画时段；
  3. 一行都放不下 → **不画文字**，靠点击弹出详情。
  绝不压缩、绝不截半个字。
- **窄屏降级**：轨道时间带总高有限（手机 ~234dp），24 小时压进去 1 小时只有 ~10dp。
  所以纵轴时间只在缩放 ≥ 某阈值时启用「按时长画」；低于阈值退回现在的「按开始点画细条」。
  这条要写在代码注释里，避免以后有人以为「怎么放大了才准」。

## 5. 编辑页

`app/src/main/java/com/luolit/app/feature/tasks/TaskEditor.kt`。

### 5.1 现在能改什么

名称、类型（可点已有类型 chip，也可直接输入新的）、单次/持续、开始日期、结束日期、
单个时间点或全天、备注、跳转方式与目标、删除。

### 5.2 要改成什么

| 项 | 目标交互 |
|---|---|
| 类型 | 已有类型做成选择器（列表 / 下拉），带「新建类型」入口；不再靠横排 chip 猜 |
| 应用跳转 | 从**已安装应用列表**里选（带搜索），不再手输包名；网址仍手输 |
| 时间 | 开始时间 + 结束时间；「全天」作为开关 |
| 日期 | 横向日期表：拖动选一段连续范围，**点击可单独加/去掉某天** |
| 单日时段 | 点排期图上某一天 → 进入「这一天的时段」编辑；也可在这里列出所有被改过的天 |

实现注意：

- 查已安装应用需要 `PackageManager`，且 **Android 11+ 要在 Manifest 加 `<queries>`**
  （`ACTION_MAIN` + `CATEGORY_LAUNCHER`）。现在的 `app/src/main/AndroidManifest.xml` 里没有 `<queries>`，
  不加就查不到应用列表，只会拿到自己。
- 日期表选中/取消的结果落到 `excludedDays`（相对范围），不要再引入第三种日期字段。

## 6. 已经实现的

| 能力 | 代码 | 测试 |
|---|---|---|
| 任务模型与校验（名称、日期区间、网址/包名格式） | `app/src/main/java/com/luolit/app/model/ScheduledTask.kt` | `app/src/test/java/com/luolit/app/data/TaskScheduleControllerTest.kt` |
| 本地持久化（独立偏好文件，JSON 列表） | `app/src/main/java/com/luolit/app/data/campus/TaskScheduleController.kt` | 同上 |
| 新增 / 编辑 / 删除；编辑时保留仍在新范围内的完成记录 | 同上 | 同上 |
| 逐日打卡与取消 | 同上 | 同上 |
| 当天任务列表，按类型分组，未完成在前 | `app/src/main/java/com/luolit/app/feature/tasks/TaskScheduleScreen.kt` | — |
| 空状态、跳转失败提示 | 同上 | — |
| 跳转：网址 / 应用包名 | 同上 | — |
| 分组排期图：按类型分轨、重叠自动错开 | `app/src/main/java/com/luolit/app/feature/tasks/TimelineLayout.kt` | `app/src/test/java/com/luolit/app/feature/tasks/TimelineLayoutTest.kt` |
| 双指缩放（日宽 + 时段高度）、拖动、点击选日期 | `app/src/main/java/com/luolit/app/feature/tasks/TaskTimeline.kt` | 同上 |
| 编辑页（当前字段集） | `app/src/main/java/com/luolit/app/feature/tasks/TaskEditor.kt` | — |
| 入口：校园生活页首行 + 设置里「校园生活」兜底组 | `app/src/main/java/com/luolit/app/feature/campus/CampusScreen.kt` | `app/src/test/java/com/luolit/app/PushedPageEntryTest.kt` |
| 推入页路由 `tasks` | `app/src/main/java/com/luolit/app/ui/native/NativeApp.kt` | 同上 |

## 7. 还没实现的（按提出顺序）

| # | 需求 | 现状 | 依赖 |
|---|---|---|---|
| 1 | 右上角「排期 / 执行」切换 | 只有一个页面，随时可编辑 | 先定默认模式与持久化位置 |
| 2 | 小条文字不被压缩 | 不足 45dp 不画，够宽单行省略 | 见 4.3 的三档策略 |
| 3 | 应用跳转从已安装列表选 | 手输包名 + 正则校验 | Manifest 加 `<queries>` |
| 4 | 类型从已有类型里选 | 编辑页有 chip，可点选已有，也可输入新值 | 改成正式选择器 + 新建入口 |
| 5 | 时间要有开始与结束 | 只有单个时间点 | 数据模型加 `defaultStart` / `defaultEnd` |
| 6 | 纵轴显示时间范围（二维卡片） | 只按开始点定位，条高固定 | 见 4.3 |
| 7 | 日期滑选范围 + 点选单日开关 | 只有起止两个日期选择器 | 数据模型加 `excludedDays` |
| 8 | 单日时段编辑，与排期图联动 | 无 | 数据模型加 `dayTimes`，排期图接点击 |

## 8. 已知的实现短板

这几条是当前代码的事实，排期时要一起处理，别等到用户撞上：

| 问题 | 后果 |
|---|---|
| 解析整份 JSON 失败就静默变空列表，且 `startDay` 没有默认值 | 一条坏记录 → 全部任务消失；下一次保存把空列表写回文件，**永久丢失** |
| 写盘用 `apply()` 后立刻更新内存 | 进程紧接着被杀会丢最后一条 |
| 保存用 `require()` 抛异常 | 任何绕过界面校验的调用会崩 |
| 编辑页解析 `time` 没有保护（时间轴那边有） | 数据里出现非 `HH:mm` 会崩在组合期 |
| 「全天」chip 点已选中的自己会变成 `08:00` | 标签与行为相反 |
| `fullLogout` 不清任务，但提示说「本地数据已清除」 | 提示是假话；手动考试被清、任务不清，同类数据两种待遇 |
| 任务不进 WebDAV | 换手机任务全丢，且无提示（与「课表进同步包」的动机冲突） |
| 时间轴「跟随选中日」只以选中日为 key | 缩放后不重新判断，选中的日期可能移出视野 |
| 文档与目录：`docs/ARCHITECTURE.md` 的目录树、路由表、`README.md` 功能清单都没有任务日程 | 下一任维护者找不到 |

## 9. 待决策

1. **任务是否进 WebDAV 同步？** 进 → 需要第四个通道 + 基线 + 合并规则（任务有删除，会踩到和考试一样的「删除被并回来」问题）。不进 → 换手机丢数据，至少要在界面上说明。
2. **「完全退出」是否清任务？** 清 → 符合提示文案。不清 → 要把提示改成「账号数据与网盘配置已清除」。
3. **日期用「范围 + 排除」还是「显式集合」？** 倾向范围 + 排除。
4. **跨天时段是否允许？** 允许的话排期图第一版只画到 24:00 截断。
5. **执行模式能否改完成日期？** 建议不能，只能在今天打卡。
6. **纵轴时间带多高才启用「按时长画」？** 需要一个具体阈值，写进代码常量。

## 10. 实现顺序

1. **数据模型与迁移**：`defaultStart` / `defaultEnd` / `excludedDays` / `dayTimes`，
   同时修掉第 8 节里会丢数据的那两条（逐条解析 + 写盘失败要报错）。
2. **编辑页**：开始/结束时间、类型选择器、应用选择器（含 `<queries>`）、日期表滑选。
3. **两个模式**：右上角切换 + 权限矩阵 + 持久化。
4. **排期图**：按时长画卡片、文字三档策略、轨道按可见日期过滤、点某天进单日时段。
5. **补齐文档**：`ARCHITECTURE.md` 的目录树与路由表、`README.md` 功能清单。

每步的验收：能装到真机点到底，且对应单测覆盖「空数据 / 坏数据 / 单日覆盖」。

## 11. 相关文件

| 文件 | 作用 |
|---|---|
| `app/src/main/java/com/luolit/app/model/ScheduledTask.kt` | 任务模型与校验 |
| `app/src/main/java/com/luolit/app/data/campus/TaskScheduleController.kt` | 持久化与增删改、打卡 |
| `app/src/main/java/com/luolit/app/feature/tasks/TaskScheduleScreen.kt` | 当天列表页 |
| `app/src/main/java/com/luolit/app/feature/tasks/TaskEditor.kt` | 编辑弹层 |
| `app/src/main/java/com/luolit/app/feature/tasks/TaskTimeline.kt` | 排期图绘制与手势 |
| `app/src/main/java/com/luolit/app/feature/tasks/TimelineLayout.kt` | 轨道与卡片位置计算（纯函数） |
| `app/src/main/java/com/luolit/app/data/AppContainer.kt` | 控制器装配 |
| `app/src/main/java/com/luolit/app/ui/native/NativeApp.kt` | 路由 `tasks` |
| `app/src/test/java/com/luolit/app/data/TaskScheduleControllerTest.kt` | 存储与打卡的约定 |
| `app/src/test/java/com/luolit/app/feature/tasks/TimelineLayoutTest.kt` | 布局的约定 |
