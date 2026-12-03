package com.luolit.app.ui.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.HapticFeedbackConstants
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.luolit.app.data.AuthLog
import com.luolit.app.data.DeviceLocation
import com.luolit.app.data.HelpDoc
import com.luolit.app.data.ManualExam
import com.luolit.app.data.Store
import com.luolit.app.notify.BackgroundHealth
import com.luolit.app.ui.DavPreset
import com.luolit.app.ui.NameMode
import com.luolit.app.ui.Route
import com.luolit.app.ui.TaskViewModel
import com.luolit.app.ui.ThemeMode
import com.luolit.app.ui.UiState
import com.luolit.app.ui.theme.FontScale
import com.luolit.app.ui.theme.UiStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Web 与原生之间的那层桥。
 *
 * ## 边界划在哪
 *
 * **界面归 Web，能力归原生。** Web 被允许做四类事：读快照、改偏好、改手动考试、
 * 触发只有原生能做的事（登录、刷新、拉帮助文档）。
 * 所有网络请求、Cookie、本地存储、WebDAV、小组件都还在 Kotlin 里——
 * 把数据通路也搬到 Web 意味着要重写一遍登录、缓存和同步，那不是"换界面"，那是重做 App。
 *
 * ## 两条通路，方向不同
 *
 * - Web → 原生：`@JavascriptInterface` 方法，参数只能是基本类型/String（不能传对象）；
 * - 原生 → Web：`evaluateJavascript` 注入 `window.__neo.apply(json)`。
 *
 * 用"注册一个全局函数"而不是 Web 侧轮询：state 是 StateFlow，一变就推一次；
 * 轮询要么太密（费电）要么太疏（切主题慢半拍）。
 */
class WebBridge(
    private val activity: Activity,
    private val vm: TaskViewModel,
    private val store: Store,
    private val version: String,
) {

    private var web: WebView? = null
    @Volatile private var webReady = false
    @Volatile private var latestState: UiState? = null
    private var pushJob: Job? = null

    var onRequestNotificationPermission: (() -> Unit)? = null
    var onRequestBatteryOptimization: (() -> Unit)? = null
    var onRequestExactAlarmPermission: (() -> Unit)? = null
    var onRequestLocationPermission: ((onGranted: () -> Unit) -> Unit)? = null
    var onExportLogDocument: ((fileName: String, content: String) -> Unit)? = null

    /**
     * 只有"拉手册"用得到的一支协程。
     *
     * 其余动作都是同步改一行状态，走 [onUi]；为了一个网络请求去引入 ViewModel 的
     * viewModelScope 会把生命周期绑到 Activity 上，页面退出后还在往回推。
     * 这支 scope 由 [release] 明确取消。
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun attach(view: WebView) {
        web = view
    }

    /** 全量快照。Web 启动时取一次，之后靠 [push] 增量推。 */
    @JavascriptInterface
    fun state(): String = snapshot()

    @JavascriptInterface
    fun setDark(dark: Boolean) = onUi { vm.setDark(dark) }

    @JavascriptInterface
    fun setThemeMode(mode: String) = onUi { vm.setThemeMode(ThemeMode.of(mode)) }

    @JavascriptInterface
    fun setFontScale(name: String) = onUi { vm.setFontScale(FontScale.of(name)) }

    @JavascriptInterface
    fun openLogin() = onUi { vm.requestLogin() }

    @JavascriptInterface
    fun refresh() = onUi { vm.refresh() }

    @JavascriptInterface
    fun logout() = onUi { vm.logout() }

    @JavascriptInterface
    fun fullLogout() = onUi { vm.fullLogout() }

    /** Web 挂载完 `window.__neo` 后主动握手，立刻把最新状态推过去，不再靠死等固定延迟。 */
    @JavascriptInterface
    fun ready() = onUi { onPageReady() }

    @JavascriptInterface
    fun stepWeek(delta: Int) = onUi {
        val weeks = vm.state.value.snapshot?.data?.weeks
        if (!weeks.isNullOrEmpty()) {
            vm.onWeek((vm.state.value.weekIndex + delta).coerceIn(0, weeks.lastIndex))
        }
    }

    @JavascriptInterface
    fun setWeekIndex(index: Int) = onUi {
        val weeks = vm.state.value.snapshot?.data?.weeks
        if (weeks.isNullOrEmpty()) return@onUi
        val target = index.coerceIn(0, weeks.lastIndex)
        if (vm.state.value.weekIndex != target) vm.onWeek(target)
    }

    /** 概览学期进度条的上滑跳转：定位到某一周并切到课表页。 */
    @JavascriptInterface
    fun jumpWeek(index: Int) = onUi {
        val weeks = vm.state.value.snapshot?.data?.weeks
        if (weeks.isNullOrEmpty()) return@onUi
        vm.onWeek(index.coerceIn(0, weeks.lastIndex))
        vm.onRoute(Route.Week)
    }

    @JavascriptInterface
    fun setUiStyle(style: String) = onUi { vm.setUiStyle(UiStyle.of(style)) }

    @JavascriptInterface
    fun setDynamicColor(on: Boolean) = onUi { vm.setDynamicColor(on) }

    @JavascriptInterface
    fun setSeedColor(id: String) = onUi { vm.setSeedColor(id) }

    @JavascriptInterface
    fun setAmoled(on: Boolean) = onUi { vm.setAmoled(on) }

    @JavascriptInterface
    fun setScheduleViewMode(mode: String) = onUi { vm.setScheduleViewMode(mode) }

    @JavascriptInterface
    fun setHideEmptyWeekend(on: Boolean) = onUi { vm.setHideEmptyWeekend(on) }

    @JavascriptInterface
    fun setScheduleDays(days: Int) = onUi { vm.setScheduleDays(days) }

    @JavascriptInterface
    fun consumeRouteHint() = onUi { vm.consumeRouteHint() }

    @JavascriptInterface
    fun consumeToast() = onUi { vm.consumeToast() }

    @JavascriptInterface
    fun haptic(kind: String) = onUi {
        // 设置里的「震动反馈」关掉后，Web 侧的每一次点击都不该再震
        if (!vm.state.value.haptics) return@onUi
        val constant = when (kind) {
            "long" -> HapticFeedbackConstants.LONG_PRESS
            "toggle" -> HapticFeedbackConstants.CLOCK_TICK
            else -> HapticFeedbackConstants.VIRTUAL_KEY
        }
        web?.performHapticFeedback(constant)
    }

    @JavascriptInterface
    fun toast(text: String) = onUi {
        if (text.isNotBlank()) Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
    }

    /* ---------------- 手动考试 ---------------- */

    /**
     * 新增或修改一场手动考试。参数是一段 JSON，字段见 [ExamDraft]。
     *
     * 为什么收 JSON 而不是七八个 String 参数：`@JavascriptInterface` 的签名一旦定下就
     * 很难改（Web 侧要同步改、老版本 APK 还要兼容），而表单字段以后大概率会加。
     * 一段 JSON 只依赖字段名，缺字段走默认值，加字段不动签名。
     *
     * 校验与归一全部复用 [ManualExam]：那是原生编辑器用的同一套规则，
     * 两套界面不能对"什么算合法"给出不同答案。
     */
    @JavascriptInterface
    fun saveExam(json: String) = onUi {
        val draft = runCatching { DRAFT_JSON.decodeFromString<ExamDraft>(json) }.getOrNull()
        if (draft == null) {
            Toast.makeText(activity, "考试信息读出失败", Toast.LENGTH_SHORT).show()
            return@onUi
        }
        val problem = ManualExam.validate(draft.course, draft.date, draft.start, draft.end, draft.term)
        if (problem != null) {
            Toast.makeText(activity, problem, Toast.LENGTH_SHORT).show()
            return@onUi
        }
        vm.saveManualExam(
            ManualExam.toExam(
                course = draft.course,
                date = draft.date,
                startTime = draft.start,
                endTime = draft.end,
                place = draft.place,
                seat = draft.seat,
                term = draft.term.ifBlank { vm.state.value.snapshot?.data?.term?.label.orEmpty() },
                id = draft.id,
                note = draft.note,
            ),
        )
    }

    @JavascriptInterface
    fun deleteExam(id: String) = onUi { vm.deleteManualExam(id) }

    @JavascriptInterface
    fun setExamTerm(code: String) = onUi { vm.onExamTerm(code) }

    /* ---------------- 导航排布 ---------------- */

    @JavascriptInterface
    fun moveTab(id: String, up: Boolean) = onUi {
        WebState.routeOf(id)?.let { vm.moveRoute(it, up) }
    }

    @JavascriptInterface
    fun setTabVisible(id: String, visible: Boolean) = onUi {
        WebState.routeOf(id)?.let { vm.setRouteVisible(it, visible) }
    }

    @JavascriptInterface
    fun resetNav() = onUi { vm.resetNav() }

    /* ---------------- 概览卡片排布 ---------------- */

    @JavascriptInterface
    fun moveOverview(id: String, up: Boolean) = onUi {
        WebState.sectionOf(id)?.let { vm.moveOverviewSection(it, up) }
    }

    @JavascriptInterface
    fun setOverviewVisible(id: String, visible: Boolean) = onUi {
        WebState.sectionOf(id)?.let { vm.setOverviewSectionVisible(it, visible) }
    }

    @JavascriptInterface
    fun resetOverview() = onUi { vm.resetOverview() }

    /* ---------------- 偏好 ---------------- */

    @JavascriptInterface
    fun setNameMode(mode: String) = onUi { vm.setNameMode(NameMode.of(mode)) }

    @JavascriptInterface
    fun setNickname(value: String) = onUi { vm.setNickname(value) }

    @JavascriptInterface
    fun setHaptics(on: Boolean) = onUi { vm.setHaptics(on) }

    /** 定时刷新：scope 为 edu / card，两套账户独立。 */
    @JavascriptInterface
    fun setAutoRefresh(scope: String, on: Boolean) = onUi { vm.setAutoRefresh(scope, on) }

    @JavascriptInterface
    fun setAutoRefreshMinutes(scope: String, minutes: Int) = onUi {
        vm.setAutoRefreshMinutes(scope, minutes)
    }

    /* ---------------- 校园卡 ---------------- */

    @JavascriptInterface
    fun bindCard() = onUi { vm.requestCardBind() }

    @JavascriptInterface
    fun refreshCard() = onUi { vm.refreshCard() }

    @JavascriptInterface
    fun rechargeCard(amount: Int) = onUi { vm.rechargeCard(amount) }

    @JavascriptInterface
    fun refreshPower() = onUi { vm.refreshPower() }

    @JavascriptInterface
    fun rechargePower(amount: String, roomId: String) = onUi { vm.rechargePower(amount, roomId) }

    @JavascriptInterface
    fun unbindCard() = onUi { vm.unbindCard() }

    /* ---------------- 教务自动登录 ---------------- */

    @JavascriptInterface
    fun saveEduAuto(account: String, password: String) = onUi {
        vm.saveEduAuto(account, password)
    }

    @JavascriptInterface
    fun saveEduLocal(account: String, password: String) = onUi {
        vm.saveEduLocal(account, password)
    }

    @JavascriptInterface
    fun clearEduAuto() = onUi { vm.disableEduAuto() }

    @JavascriptInterface
    fun saveSsoAuto(account: String, password: String) = onUi {
        vm.saveSsoAuto(account, password)
    }

    @JavascriptInterface
    fun setSsoAutoLogin(on: Boolean) = onUi { vm.setSsoAutoLogin(on) }

    @JavascriptInterface
    fun simulateSsoOffline() = onUi { vm.simulateSsoOffline() }

    @JavascriptInterface
    fun testSsoAutoLogin() = onUi { vm.testSsoAutoLogin() }

    @JavascriptInterface
    fun clearSsoAuto() = onUi { vm.disableSsoAuto() }

    /* ---------------- WebDAV ---------------- */

    @JavascriptInterface
    fun applyDavPreset(name: String) = onUi {
        DavPreset.entries.firstOrNull { it.name == name }?.let { vm.applyDavPreset(it) }
    }

    @JavascriptInterface
    fun setDavServer(value: String) = onUi { vm.setDavServer(value) }

    @JavascriptInterface
    fun setDavDirectory(value: String) = onUi { vm.setDavDirectory(value) }

    @JavascriptInterface
    fun setDavUser(value: String) = onUi { vm.setDavUser(value) }

    @JavascriptInterface
    fun setDavPassword(value: String) = onUi { vm.setDavPassword(value) }

    @JavascriptInterface
    fun setDavAutoUpload(on: Boolean) = onUi { vm.setDavAutoUpload(on) }

    @JavascriptInterface
    fun setDavAutoDownload(on: Boolean) = onUi { vm.setDavAutoDownload(on) }

    @JavascriptInterface
    fun testDav() = onUi { vm.testDav() }

    @JavascriptInterface
    fun davUpload() = onUi { vm.davUpload() }

    @JavascriptInterface
    fun davDownload() = onUi { vm.davDownload() }

    @JavascriptInterface
    fun davConfirmImport() = onUi { vm.davConfirmImport() }

    @JavascriptInterface
    fun davCancelImport() = onUi { vm.davCancelImport() }

    @JavascriptInterface
    fun dismissDavMessage() = onUi { vm.dismissDavMessage() }

    /* ---------------- 帮助文档 ---------------- */

    /**
     * 缓存里的手册。同步返回：读一个几十 KB 的本地文件，不值得为它设计一套回调。
     *
     * 返回 `{"text": "...", "time": 1700000000000}`；没有缓存时 text 为空串。
     */
    @JavascriptInterface
    fun helpDoc(): String = buildJsonObject {
        put("text", HelpDoc.readCache(activity).orEmpty())
        put("time", HelpDoc.cacheTime(activity))
        put("source", HelpDoc.SOURCE_LABEL)
    }.toString()

    /**
     * 后台拉一次最新手册，拿到后推回 Web。
     *
     * 手册在 Gitee 上，跨域直连会被 CORS 挡掉，所以下载留在原生；Web 只负责显示。
     * 结果走 `window.__neo.help(json)`，失败也推（带 message），让界面能说清为什么没更新。
     */
    @JavascriptInterface
    fun fetchHelp() {
        // 显式 void：@JavascriptInterface 的返回值只认基本类型/String，返回 Job 会在调用时炸
        scope.launch {
            val payload = runCatching { HelpDoc.fetch(activity) }.fold(
                onSuccess = { text ->
                    buildJsonObject {
                        put("ok", true)
                        put("text", text)
                        put("time", HelpDoc.cacheTime(activity))
                        put("source", HelpDoc.SOURCE_LABEL)
                        put("message", JsonNull)
                    }
                },
                onFailure = { e ->
                    buildJsonObject {
                        put("ok", false)
                        put("time", HelpDoc.cacheTime(activity))
                        put("source", HelpDoc.SOURCE_LABEL)
                        put("message", JsonPrimitive(e.message ?: "拉取文档失败"))
                    }
                },
            )
            deliver(payload.toString()) { "window.__neo&&window.__neo.help(${JSONObject.quote(it)})" }
        }
    }

    @JavascriptInterface
    fun checkUpdate() = onUi { vm.checkUpdate(version) }

    /* ---------------- 统一身份诊断日志与提醒/后台保活 ---------------- */

    @JavascriptInterface
    fun setClassReminder(on: Boolean) = onUi { vm.setClassReminder(on) }

    @JavascriptInterface
    fun setPowerLowAlert(on: Boolean) = onUi { vm.setPowerLowAlert(on) }

    @JavascriptInterface
    fun setCheckinReminder(on: Boolean) = onUi { vm.setCheckinReminder(on) }

    @JavascriptInterface
    fun refreshCheckin(withLocation: Boolean) = onUi {
        if (withLocation && !DeviceLocation.hasPermission(activity)) {
            onRequestLocationPermission?.invoke { vm.refreshCheckin(withLocation = true) }
                ?: vm.refreshCheckin(withLocation = false)
        } else {
            vm.refreshCheckin(withLocation = withLocation)
        }
    }

    @JavascriptInterface
    fun locateCheckin() = onUi {
        if (!DeviceLocation.hasPermission(activity)) {
            onRequestLocationPermission?.invoke { vm.locateCheckin() }
                ?: vm.locateCheckin()
        } else {
            vm.locateCheckin()
        }
    }

    @JavascriptInterface
    fun submitCheckin() = onUi {
        if (!DeviceLocation.hasPermission(activity)) {
            onRequestLocationPermission?.invoke { vm.submitCheckin() }
                ?: vm.submitCheckin()
        } else {
            vm.submitCheckin()
        }
    }

    @JavascriptInterface
    fun openCheckinWeb() = onUi { vm.openCheckinWeb() }

    /* ---------------- 澡堂用水码 ---------------- */

    @JavascriptInterface
    fun refreshBath() = onUi { vm.refreshBath() }

    @JavascriptInterface
    fun setBathDefaultRoom(code: String) = onUi { vm.setBathDefaultRoom(code) }

    @JavascriptInterface
    fun selectBathRoom(code: String) = onUi { vm.selectBathRoom(code) }

    @JavascriptInterface
    fun selectBathSlot(slot: String) = onUi { vm.selectBathSlot(slot) }

    @JavascriptInterface
    fun orderBath(code: String, slot: String) = onUi { vm.orderBath(code, slot) }

    @JavascriptInterface
    fun revokeBath(orderNo: String) = onUi { vm.revokeBath(orderNo) }

    @JavascriptInterface
    fun setKeepAlive(on: Boolean) = onUi { vm.setKeepAlive(on) }

    @JavascriptInterface
    fun runKeepAliveNow() = onUi { vm.runKeepAliveNow() }

    @JavascriptInterface
    fun refreshBackgroundHealth() = onUi { vm.refreshBackgroundHealth() }

    @JavascriptInterface
    fun requestNotificationPermission() = onUi { onRequestNotificationPermission?.invoke() }

    @JavascriptInterface
    fun requestBatteryOptimization() = onUi { onRequestBatteryOptimization?.invoke() }

    @JavascriptInterface
    fun requestExactAlarmPermission() = onUi { onRequestExactAlarmPermission?.invoke() }

    @JavascriptInterface
    fun openAppDetailsSettings() = onUi {
        runCatching { activity.startActivity(BackgroundHealth.appDetailsIntent(activity)) }
    }

    @JavascriptInterface
    fun authLog(): String = AuthLog.readAll()

    @JavascriptInterface
    fun clearAuthLog() = AuthLog.clear()

    @JavascriptInterface
    fun exportAuthLog() = onUi {
        val text = AuthLog.readAll()
        if (text.isBlank()) {
            Toast.makeText(activity, "暂无诊断日志可导出", Toast.LENGTH_SHORT).show()
            return@onUi
        }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val fileName = "luolit-auth-log-$stamp.txt"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) { saveToDownloadsQ(fileName, text) }
                Toast.makeText(
                    activity,
                    if (ok) "已导出到下载目录：$fileName" else "导出日志失败",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        } else {
            onExportLogDocument?.invoke(fileName, text)
        }
    }

    @JavascriptInterface
    fun shareAuthLog() = onUi {
        val text = AuthLog.readAll()
        if (text.isBlank()) {
            Toast.makeText(activity, "暂无诊断日志可分享", Toast.LENGTH_SHORT).show()
            return@onUi
        }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val fileName = "luolit-auth-log-$stamp.txt"
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(activity.cacheDir, "logs").apply { mkdirs() }
                    File(dir, fileName).apply { writeText(text, Charsets.UTF_8) }
                }.getOrNull()
            }
            if (file == null) {
                Toast.makeText(activity, "生成日志文件失败", Toast.LENGTH_SHORT).show()
                return@launch
            }
            runCatching {
                val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, fileName)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                activity.startActivity(Intent.createChooser(intent, "分享诊断日志"))
            }.onFailure {
                Toast.makeText(activity, "无法调起系统分享", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveToDownloadsQ(fileName: String, content: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching {
            val resolver = activity.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
            resolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            } ?: return false
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        }.getOrDefault(false)
    }

    @JavascriptInterface
    fun copyText(text: String): Boolean {
        val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        cm.setPrimaryClip(ClipData.newPlainText("luolit-auth-log", text))
        return true
    }

    /**
     * 用系统浏览器打开一个 http(s) 地址。
     *
     * 版本页里的「下载新版本」和仓库地址都得走这里：在 WebView 里直接跳转会把这个
     * 单页应用整个顶掉，下载 APK 也会被 WebView 当成页面加载。
     */
    @JavascriptInterface
    fun openUrl(url: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        onUi {
            runCatching {
                activity.startActivity(
                    android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)),
                )
            }
        }
    }

    /* ---------------------------------------------------------------- */

    private fun snapshot(): String =
        WebState.snapshot(vm.state.value, version, store.cookie.isNotBlank(), activity)

    fun onPageReady() {
        webReady = true
        latestState?.let { push(it) }
    }

    /**
     * 状态变了就推一次。
     *
     * JSON 序列化放在 [Dispatchers.Default] 上跑，避免每次小状态变更都在主线程全量序列化
     * 整学期课表；并发更新时取消前一次未完成的序列化，保证只送达最新一份。
     * JSON 先 quote 成字符串常量再交给 JS 解析，而不是直接把对象字面量塞进脚本：
     * 课程名里出现引号、反斜杠、U+2028 都不会把脚本撕开（那类字符在 JS 里是换行符）。
     */
    fun push(state: UiState) {
        latestState = state
        val view = web ?: return
        if (!webReady) return
        val loggedIn = store.cookie.isNotBlank()
        pushJob?.cancel()
        pushJob = scope.launch {
            val payload = withContext(Dispatchers.Default) {
                WebState.snapshot(state, version, loggedIn, activity)
            }
            val code = "window.__neo&&window.__neo.apply(${JSONObject.quote(payload)})"
            view.post { runCatching { view.evaluateJavascript(code, null) } }
        }
    }

    /** 把一段脚本丢到 WebView 的 UI 线程上跑；WebView 还没建好时静默丢弃。 */
    private inline fun deliver(payload: String, crossinline script: (String) -> String) {
        val view = web ?: return
        val code = script(payload)
        view.post { runCatching { view.evaluateJavascript(code, null) } }
    }

    private inline fun onUi(crossinline block: () -> Unit) {
        activity.runOnUiThread { runCatching { block() } }
    }

    /**
     * 页面销毁时停掉后台任务。
     *
     * 拉手册是一次网络请求，页面都没了还往回推，等于持有一个已经 detach 的 WebView。
     */
    fun release() {
        pushJob?.cancel()
        scope.cancel()
        webReady = false
        web = null
    }

    /**
     * Web 提交的考试草稿。
     *
     * 与 [com.luolit.app.data.Exam] 分开：那边是存储模型（有 `manual`、`week`、`term` 键
     * 这类 Web 不关心的字段），这里只收表单上真有的东西，缺字段一律走默认值。
     */
    @Serializable
    private data class ExamDraft(
        val id: String = "",
        val course: String = "",
        val date: String = "",
        val start: String = "",
        val end: String = "",
        val place: String = "",
        val seat: String = "",
        val note: String = "",
        val term: String = "",
    )

    companion object {
        /** Web 传来的 JSON 里可能带我们没列出的键（新版本页面 + 旧版本 APK），忽略即可。 */
        private val DRAFT_JSON = Json { ignoreUnknownKeys = true }
    }
}
