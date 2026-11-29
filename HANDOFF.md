# HANDOFF

- **交班时间**：2026-11-29 11:44
- **交班 Agent**：Antigravity
- **运行系统**：Linux
- **Git 状态**：分支 `NextVision`，有未提交改动（含认证/刷新/日志 5 项 bug 修复、设置同步状态登录按钮、课前 15 分钟通知、电费低于 10 度变红与告警、路线二后台保活定期探针与权限自检、日志导出/分享，以及 `app/src/main/assets/www/` 重新构建产物）

## 1. 当前目标与已完成

### 本轮已完成
1. **建立交接白板**：在项目根目录创建并持续更新 `HANDOFF.md`。
2. **设置页「同步状态」未登录入口**：
   - 改动文件：`web/src/screens/Settings.vue`。
   - 前两项（`教务账户`、`统一身份账户`）在未登录 / 登录已失效时显示紧凑「登录」按钮，已登录态保持不变。
3. **路线二：统一身份后台定期保活探针 + 权限自检（先验证 1~2 天保活效果，查寝暂缓）**：
   - 新增：`app/src/main/java/com/luolit/app/notify/KeepAliveScheduler.kt`、`app/src/main/java/com/luolit/app/notify/KeepAliveProbeJob.kt`、`app/src/main/java/com/luolit/app/notify/BackgroundHealth.kt`、`app/src/main/java/com/luolit/app/notify/BootReceiver.kt`。
   - 改动：`app/src/main/AndroidManifest.xml`、`app/src/main/java/com/luolit/app/data/Store.kt`、`app/src/main/java/com/luolit/app/ui/TaskViewModel.kt`、`app/src/main/java/com/luolit/app/ui/web/WebState.kt`、`app/src/main/java/com/luolit/app/ui/web/WebBridge.kt`、`app/src/main/java/com/luolit/app/ui/web/WebShell.kt`、`web/src/screens/settings/RemindersPage.vue`、`web/src/screens/Settings.vue`。
   - 使用系统内置 `JobScheduler` 每 15 分钟轻量探活 `ecard` 与 `zhyd`（不拉 60 条历史明细），`TGC` 有效时自动静默换票；完整记录 `[KeepAlive]` 排程/取消、耗时与唤醒间隔（`gapMin` / `ms`）、`batteryIgnored`、任务被系统提前中断（`onStopJob`）与开机恢复（`boot-resync`）；设置「提醒与后台保活」页可开关探针、一键「立即探测一次」，并实时自检通知权限、忽略电池优化、精确闹钟权限、调度队列状态与提供快捷授权/应用详情跳转。
4. **本地通知（课前 15 分钟提醒 + 电费低于 10 度变红与通知）**：
   - 新增：`app/src/main/java/com/luolit/app/notify/AppNotifier.kt`、`app/src/main/java/com/luolit/app/notify/ClassReminderScheduler.kt`、`app/src/main/java/com/luolit/app/notify/ClassReminderReceiver.kt`、`app/src/main/java/com/luolit/app/notify/PowerAlertChecker.kt`。
   - 改动：`web/src/screens/Overview.vue`、`web/src/styles/m3e.css`、`web/src/styles/neo.css`、`web/src/App.vue`、`web/src/lib/bridge.js`、`web/src/lib/mock.js`。
   - 课前 15 分钟精确链式调度通知（展示课程名称、时间与地点），支持独立开关与开机/刷新同步；剩余电量 `< 10` 度时概览电费卡片与详情页变红警示，并支持独立开关通知（12 小时冷却去重，充值回 10 度以上自动重置）。
5. **诊断日志导出与分享**：
   - 新增：`app/src/main/res/xml/file_paths.xml`。
   - 改动：`web/src/screens/settings/AuthLogPage.vue`、`web/src/components/Icon.vue`、`app/src/main/java/com/luolit/app/ui/web/WebBridge.kt`、`app/src/main/java/com/luolit/app/ui/web/WebShell.kt`。
   - 支持一键导出 `.txt` 到系统下载目录（Android 10+ 走 `MediaStore.Downloads` 免权限直存，低版本走 SAF `CreateDocument`）以及经 `FileProvider` 直接调起系统分享。
6. **前期认证/刷新/日志 5 项修复**（已一并验证保留）：移除纯 HTTP `loginFromSso`、串行化 WebView 换票、无 `TGC` 短路防撞墙、用电明细按天缓存、`LitApi`/`DataService` `-401` 熔断、`AuthLog` 学号与 `;jsessionid=` 脱敏。
7. **补充单元测试**：
   - 新增：`app/src/test/java/com/luolit/app/notify/ClassReminderSchedulerTest.kt`、`app/src/test/java/com/luolit/app/notify/PowerAlertAndKeepAliveTest.kt`、`app/src/test/java/com/luolit/app/data/CasSsoTest.kt`、`app/src/test/java/com/luolit/app/data/LitApiAuthTest.kt`。
   - 更新：`app/src/test/java/com/luolit/app/data/AuthLogTest.kt`、`app/src/test/java/com/luolit/app/data/PowerForecastTest.kt`。

### 已运行的验证与结果
- Web 前端：`cd web && npm test`（4/4 通过）+ `npm run build`（产物同步至 `app/src/main/assets/www/`）。
- Android 单测：`JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew :app:testDebugUnitTest --offline`：**BUILD SUCCESSFUL**，共 383 项测试，0 失败，0 错误，1 项已有跳过（`com.luolit.app.data.DavStoreTest.密码落盘的是密文 且能解回原值`）。

## 2. 关键决策与已知坑点

### 路线一实地探测结论（2026-11-29）
- **CAS 登录页无 `rememberMe`**：实测抓取 `ids.lit.edu.cn/authserver/login` 页面 HTML，表单仅含 `username`、`password`（`passwordEncypt`）、`execution`、`_eventId=submit`、`captcha`（滑块 `tac.min.js`）、`browserFingerprint`（`FingerprintJS` v4，Cookie 30 天），**不存在 `rememberMe` 字段**；因此 `TGC` ≈ 8 小时绝对有效期无法通过表单延寿。
- **方案定位**：排除需要个人服务器节点的云端保活方案（不适合大众分发），后续登录态稳固与新功能（查寝打卡）统一走**纯端侧路线**。

### CAS 与业务子站实测规律（11-26 ~ 11-29 日志 + 历史对比确认）
- **CAS `TGC` 为约 8 小时绝对有效期**：从完整登录时刻算起约 8 小时必失效（11-27 `07:57` 登录 → `15:55` 换票仍成功 → `16:34` 失效），期间静默换票无法延长 `TGC` 寿命。
- **子站 `JSESSIONID`（`ecard` / `zhyd`）为 30 分钟滑动闲置超时**：27~28 分钟内访问直接 `200`，31~33 分钟未访问即 `302` 踢回 CAS。
- **动态验证码触发原因**：11-29 `10:16` 登录时 `browserFingerprint` 仍在，但距上次完整登录已间隔约 50 小时（且距上次网络活动约 36 小时），CAS 服务端风控仍会二次跳转企业微信动态验证码页。
- **纯 HTTP 换票无效**：`ids.lit.edu.cn` 校验浏览器环境与指纹，纯 `HttpURLConnection` 重定向换票在 3 天日志中 100% 失败，已决策统一由 `CasSso.obtainSessionWeb` 串行承担。
- **`CookieManager.setCookie` 单测坑**：Robolectric/Android `CookieManager.setCookie(url, raw)` 按 HTTP `Set-Cookie` 语义只解析首对 `key=value`，分号后的字段会被当成属性而不是第二个 Cookie；写多条 Cookie 必须分别调用 `setCookie`。
- **真机读私有日志限制**：正式 release 包不可用 `adb shell run-as com.luolit.lite`，排查需在 App「设置 → 统一身份日志」点击「复制全部」导出。

## 3. 下一步待办（Next Steps）

1. **观察路线二端侧保活 1~2 天实际表现**：
   - 在真机开启「提醒与后台保活」中的「定期后台保活探针」并授予通知/忽略电池优化/精确闹钟权限（ColorOS 等国产 ROM 需在应用详情手动开启自启动与完全后台行为）。
   - 1~2 天后通过「设置 → 统一身份日志 → 导出文件 / 分享」导出日志，检查 `[KeepAlive]` 在跨夜/熄屏后的实际唤醒频率与子站 `JSESSIONID` 存活时长。
2. **后续接入查寝打卡（`xsfw.sec.lit.edu.cn`）**：
   - 若端侧保活验证有效，在 `KeepAliveProbeJob` 与 `CasSso` 中纳入 `xsfw` 子站预换票与保活，配合 `20:35` 考勤日提醒、定位权限自动放行与 `#/xscq/kqqdx` 打卡页直达。
3. **提交前整理**：确认是否把本轮所有改动提交到 `NextVision` 分支；工作区尚有未跟踪设计稿 `MD3升级与课表小组件优化方案.md`（非本轮产出）。

## 4. 环境与跨系统注意事项

- **路径与换行**：文档与脚本统一使用相对路径与 `/` 分隔符，代码及 Markdown 保持 `LF` 行尾。
- **JDK 与 SDK**：Android 编译要求 JDK 17（`compileOptions` / `jvmTarget = 17`），`local.properties` 仅在本机配置 Android SDK 路径且不入库。
- **构建与测试命令**：
  - Linux：`JAVA_HOME=/path/to/jdk-17 ./gradlew :app:testDebugUnitTest --offline`（构建调试包为 `:app:assembleDebug`）
  - Windows PowerShell：先确认 `JAVA_HOME`（如 `. ..\tools\env.ps1`），再执行 `.\gradlew.bat :app:testDebugUnitTest`（或 `.\gradlew.bat :app:assembleDebug`）
- **Web 前端产物**：修改 `web/` 后需运行 `npm run build` 将产物同步到 `app/src/main/assets/www/` 后再打 APK（本轮已执行并同步）。
- **无额外三方保活库**：因离线环境限制及最小依赖原则，定期探针直接采用 Android Framework 内置 `JobScheduler`（minSdk 26 原生支持）。
