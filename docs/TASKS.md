# 任务日程

> 更新于 2026-12-20。
>
> 一句话：这是一个**按天排的事情清单**。排期决定「哪天生效、几点到几点」，执行只负责「今天做没做」。

这份文档记录产品的完整意图、当前实现到哪一步、以及剩下的部分按什么顺序做。
**它不是使用说明**；用户可见的功能说明在 [`../README.md`](../README.md)。

## 1. 边界

### 1.1 它是什么

- 一个任务可以选单日、多段日期和零散日期，每个选中的日期各算一次。
- 每天可以**单独勾完成**，勾选状态按天记。
- 一个任务可以有**统一时段**（08:00–09:00），也允许**某一天单独改时段**。
- 支持一次性、每天、工作日、每周、每月、阳历每年、农历每年与自定义重复规则，也可以从安卓系统日历导入未来 30 天日程。
- 排期图横轴是日期，纵轴共用一根时间轴。各任务默认使用轮换颜色，也可以自行选色。
- 标题右侧的「日」显示所选日期已勾选格数与总格数，「总」显示所有排期格子的完成百分比。
- 排期模式的列表展示整组任务和总历时，日期有空档时同时显示实际排期天数。图上的勾标记已完成的具体日期。

### 1.2 它明确不是什么

| 不做 | 为什么 |
|---|---|
| 日历替代品 | 不支持邀请、共享或与系统日历双向同步；只做从系统日历单向导入 |
| 闹钟 / 提醒 | 目前不接通知；要做时单独一轮 |
| 子任务 / 依赖关系 | 会把这页变成项目管理工具 |

## 2. 两个模式

右上角一个切换控件，两个模式共用同一份数据，只是权限不同。

| 能力 | 排期模式 | 执行模式 |
|---|---|---|
| 看当天任务列表 | ✅ | ✅ |
| 勾完成 / 取消 | ❌ | ✅ |
| 新建 / 编辑 / 删除任务 | ✅ | ❌ |
| 选择排期日期、编辑默认时段或某一天的时段 | ✅ | ❌ |
| 打开跳转目标 | ❌ | ✅ |
| 排期图 | 可横拖卡片、缩放和切换日期 | 可缩放和切换日期 |

- 选择结果持久化到偏好，下次打开保持上次模式。
- **默认进入执行模式**：日常最高频的动作是打卡，不是编辑。

## 3. 数据模型

### 3.1 现在的字段

`app/src/main/java/com/luolit/app/model/ScheduledTask.kt`：

| 字段 | 含义 | 局限 |
|---|---|---|
| `id` | UUID | — |
| `name` | 名称 | — |
| `startDay` / `endDay` | 基础日期区间（epochDay，含两端） | 实际发生日还由增减日期与重复规则决定 |
| `excludedDays` / `extraDays` | 范围内排除日期 / 范围外额外日期 | 支持跳天、独立日期和多段日期 |
| `time`（JSON 键）/ `startTime`、`endTime` | 默认起止时间 `HH:mm` | 开始为空时是全天；结束为空画固定高度起点卡 |
| `dayTimes` | 单独改过时段的日期 | 未出现的日期用默认时段 |
| `repeatRule` | 重复规则（`TaskRepeatRule`） | 与 `TaskViewMode` 一起参与展开哪个日期发生 |
| `category` | 类型，自由文本 | 已有类型靠编辑页的 chip 提示，没有正式选择器 |
| `note` | 备注 | — |
| `target` / `targetIsApp` / `targetLabel` | 跳转目标：网址或应用包名 | 应用可用系统已安装列表选择并回显名称，也保留手输包名 |
| `dayPositions` | 卡片在当天的并列顺序 | — |
| `completedDays` | 已完成的日期集合 | 只计算仍有排期的日期 |
| `colorArgb` | 用户选择的任务颜色 | 缺省时使用默认色板 |

存储：`app/src/main/java/com/luolit/app/data/campus/TaskScheduleController.kt`，
独立的 SharedPreferences 文件 `task_schedule`，内容是整份 JSON 列表。

### 3.2 当前模型与决定点

```text
ScheduledTask
├── 基本：id / name / category / note / target / targetIsApp / targetLabel / colorArgb
├── 日期
│   ├── startDay..endDay        基础范围
│   ├── excludedDays            基础范围内排除的日期
│   ├── extraDays               基础范围外额外选中的日期
│   └── repeatRule              一次性 / 每天 / 工作日 / 每周 / 每月 / 阳历每年 / 农历每年 / 自定义
├── 时段
│   ├── startTime / endTime     默认起止时间（JSON 键 time 兼容旧数据），空 = 全天
│   └── dayTimes                单日覆盖
└── 完成
    └── completedDays           逐日打卡
```

三个决定点：

1. **日期用「范围 + 排除」还是「显式集合」**
   - 实际采用基础范围、范围内排除与范围外补充；规则生成的日期与实际排期分开保存。
   - 月历提交选中日期时，保存将最长连续段压缩为基础范围。

2. **单日覆盖的优先级**
   - 默认用统一时段；某天改过就用那天的。
   - 改统一时段时**不清理**已有覆盖（覆盖是用户明确改过的，不该被顺手抹掉）。
   - 覆盖以实际排期日期为准。移除某日会同时移除该日的时段、完成与排序记录。

3. **跨天时段**
   - `22:00–02:00` 是否允许？目前校验要求结束晚于开始，暂时不允许；将来放开时排期图只画到 24:00 截断。

### 3.3 迁移

`ScheduledTask.startTime` 用 `@SerialName("time")` 兼容旧 JSON：旧数据里的 `time` 直接读成开始时间，
新增的 `endTime` 缺省为空（渲染成固定高度起点卡而不是时长）；旧数据 `time` 为空仍为全天。

## 4. 排期图

### 4.1 画法（已实现）

`app/src/main/java/com/luolit/app/feature/tasks/TimelineLayout.kt` 算几何，
`app/src/main/java/com/luolit/app/feature/tasks/TaskTimeline.kt` 画与手势。几何是纯函数，有单测。

- **轨道**：日期列共用左侧一根时间轴，全天任务排在定时卡片上方。当前时刻红线经过的定时卡片加亮描边，底色覆盖红线以保留文字对比度。
- **全天带**：没有时间的任务横向按日期排，按日期重叠分行。
- **总览**：周览及日列较窄时，条带按日期占位，重叠任务分行，左侧时间轴收起以利用整行宽度。
- **细视图**：横轴一天一列，纵轴展开共享时刻。定时卡片从开始时间延伸至结束时间，保留最小可读高度。同日重叠卡片分列显示。
- **编辑**：排期模式下横向拖动可改日期和当天的并列顺序。点击卡片编辑该日，可以再进入整个任务。横屏时编辑器在日程右侧并排显示，竖屏时从底部打开。有效修改立即保存，「完成」用于关闭编辑器。
- **缩放**：日宽随捏合调整，纵向时刻间隔也随之改变。细视图之间缩放会保留手指下对应的时刻。左轴可上下拖动，工具栏的「周」「日」可调整查看范围。
- **年览**：排期图可切到年视图，按 12 个月卡片浏览与换年，点某天回到对应周。
- **整块图左右顶到边**，不套卡片外框，也不写「双指缩放」「当前范围暂无排期」这类说明。

### 4.2 还没做

| 项 | 说明 |
|---|---|
| 轨道按可见日期过滤 | 只在半年后有任务的类型，看本周时也占一条空轨 |
| 手动排除日 | 编辑器暂未加入逐日开关，横拖可移动某一天的发生记录 |

## 5. 编辑页

`app/src/main/java/com/luolit/app/feature/tasks/TaskEditor.kt`。

### 5.1 现在能改什么

- 「编辑整个任务」可以修改名称、类型、颜色、排期规则与日期、默认时段和折叠区里的备注与跳转。任务颜色用色谱选择。
- 重复规则支持一次性、每天、工作日、每周、每月、阳历每年、农历每年与自定义（间隔天 / 周 / 月 / 年、指定星期、每月日期 / 月末 / 第几个星期），可在规则内单独增减日期。
- 月历支持点选或取消单日、滑选当月的一段日期和清空全部日期；清空后的任务可在「未排期」重新安排。
- 点排期图上的格子或当天列表中的任务可以编辑该日的起止时间、恢复到默认时段或移除该日。起止时间通过 Mochi 小弹窗调整。
- 右下角加号菜单可「手动新建」或「导入系统日历」；首次授权后读取未来 30 天内的日程，可多选批量加入，重复导入会跳过已加入的实例。

## 6. 已经实现的

| 能力 | 代码 | 测试 |
|---|---|---|
| 任务模型与校验（名称、日期区间、起止时间、网址/包名格式） | `app/src/main/java/com/luolit/app/model/ScheduledTask.kt` | `app/src/test/java/com/luolit/app/data/TaskScheduleControllerTest.kt` |
| 重复规则（一次性 / 每天 / 工作日 / 每周 / 每月 / 阳历每年 / 农历每年 / 自定义） | `app/src/main/java/com/luolit/app/model/TaskRepeatRule.kt` | `app/src/test/java/com/luolit/app/data/TaskRepeatRuleTest.kt` |
| 系统日历导入（未来 30 天，批量勾选，跳过重复） | `app/src/main/java/com/luolit/app/feature/tasks/CalendarImportSheet.kt`、`app/src/main/java/com/luolit/app/data/campus/SystemCalendar.kt` | `app/src/test/java/com/luolit/app/data/SystemCalendarTest.kt` |
| 排期图年览（12 个月卡片、换年、点日期跳回） | `app/src/main/java/com/luolit/app/feature/tasks/TaskYearPreview.kt` | — |
| 本地持久化（独立偏好文件，JSON 列表，逐条解析） | `app/src/main/java/com/luolit/app/data/campus/TaskScheduleController.kt` | 同上 |
| 新增 / 编辑 / 删除；编辑时保留仍在新范围内的完成记录 | 同上 | 同上 |
| 逐日打卡与取消 | 同上 | 同上 |
| 视图模式（执行 / 排期）持久化，默认执行 | 同上 | 同上 |
| 排期 / 执行切换，右上角分段控件；执行模式隐藏编辑与勾选反转 | `app/src/main/java/com/luolit/app/feature/tasks/TaskScheduleScreen.kt` | — |
| 右下角「新建任务」悬浮按钮（仅排期模式） | 同上 | — |
| 当天任务列表，按类型分组，未完成在前 | 同上 | — |
| 空状态、跳转失败提示 | 同上 | — |
| 跳转：网址 / 应用（已安装列表 + 搜索） | `app/src/main/java/com/luolit/app/feature/tasks/AppPickerSheet.kt` | — |
| 分组排期图：按类型分轨、卡片高度按时长、点模式降级、重叠并排 | `app/src/main/java/com/luolit/app/feature/tasks/TimelineLayout.kt` | `app/src/test/java/com/luolit/app/feature/tasks/TimelineLayoutTest.kt` |
| 双指缩放（日宽 + 每小时高度）、拖动、「适配」、点击选日期 | `app/src/main/java/com/luolit/app/feature/tasks/TaskTimeline.kt` | 同上 |
| 编辑页（起止时间、应用选择器、类型 chip） | `app/src/main/java/com/luolit/app/feature/tasks/TaskEditor.kt` | — |
| 入口：校园生活页首行 + 设置里「校园生活」兜底组 | `app/src/main/java/com/luolit/app/feature/campus/CampusScreen.kt` | `app/src/test/java/com/luolit/app/PushedPageEntryTest.kt` |
| 推入页路由 `tasks` | `app/src/main/java/com/luolit/app/ui/native/NativeApp.kt` | 同上 |

## 7. 还没实现的

| # | 需求 | 现状 |
|---|---|---|
| 1 | 类型做成正式选择器（已有列表 + 新建入口） | 横排 chip 可点选已有、也可输入新值；类型多了会挤 |
| 2 | 轨道按可见日期过滤 | 远期任务的类型也占一条轨道 |

## 8. 已知的实现短板

这几条是当前代码的事实，排期时要一起处理，别等到用户撞上：

| 问题 | 后果 |
|---|---|
| `fullLogout` 不清任务，但提示说「本地数据已清除」 | 提示是假话；手动考试被清、任务不清，同类数据两种待遇 |
| 任务不进 WebDAV | 换手机任务全丢，且无提示（与「课表进同步包」的动机冲突） |
| 时间轴「跟随选中日」只以选中日为 key | 缩放后不重新判断，选中的日期可能移出视野 |

已经补掉的：逐条解析（坏一条不再丢全部）、写盘用 `commit`、保存不再抛异常、
时间解析加保护、`startDay` 缺字段会被跳过、编辑页「全天」不再点反。

## 9. 待决策

1. **任务是否进 WebDAV 同步？** 进 → 需要第四个通道 + 基线 + 合并规则（任务有删除，会踩到和考试一样的「删除被并回来」问题）。不进 → 换手机丢数据，至少要在界面上说明。
2. **「完全退出」是否清任务？** 清 → 符合提示文案。不清 → 要把提示改成「账号数据与网盘配置已清除」。
3. **日期用「范围 + 排除」还是「显式集合」？** 倾向范围 + 排除。
4. **跨天时段是否允许？** 现在校验要求结束晚于开始，等于暂时不允许；将来放开时排期图第一版只画到 24:00 截断。

已定：纵向走方案 A（图高固定 + 内部拖动 + 「适配」）；默认进执行模式。

## 10. 实现顺序（已完成）

1. **数据模型与迁移**：`defaultStart` / `defaultEnd` / `excludedDays` / `dayTimes`，
   同时修掉第 8 节里会丢数据的那两条（逐条解析 + 写盘失败要报错）。
2. **编辑页**：开始/结束时间、类型选择器、应用选择器（含 `<queries>`）、日期表滑选。
3. **两个模式**：右上角切换 + 权限矩阵 + 持久化。
4. **排期图**：按时长画卡片、文字三档策略、轨道按可见日期过滤、点某天进单日时段。
5. **补齐文档**：`ARCHITECTURE.md` 的目录树与路由表、`README.md` 功能清单（已补）。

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
