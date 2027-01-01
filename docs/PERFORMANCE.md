# 性能基线与测法

> 2026-12-05 实测，用于以后判断「是不是变慢了」。当前未修项在 [`DEFECTS.md`](DEFECTS.md)，
> 已修历史在 [`HISTORY.md`](HISTORY.md)。

**设备**：Redmi zorn / 1440×3200 / 600dpi / **120Hz**（`mActiveRenderFrameRate=120`）。
120Hz 下理想帧时间 8.3ms，所以 p50 超过 16ms 就已经掉到 60fps 以下。

**方法**：

```bash
adb shell dumpsys gfxinfo com.openlit.litkoi reset
# 上下滑动三次
adb shell dumpsys gfxinfo com.openlit.litkoi | sed -n '5,16p'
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
