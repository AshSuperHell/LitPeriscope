package com.luolit.app.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 应用私有存储。
 *
 * 登录态 Cookie 单独放在一个不是备份范围内的文件里；课表快照可能有几十 KB，
 * 用文件存而不是 SharedPreferences，避免在主线程做一次大字符串解析。
 */
class Store(private val context: Context) {

    private val prefs = context.getSharedPreferences("litkb", Context.MODE_PRIVATE)
    private val dataFile = File(context.filesDir, "snapshot.json")

    /**
     * 手动添加的考试单独一个文件。
     *
     * 不放进快照：快照每次刷新都被整份覆盖，手动记录混进去必然被冲掉。
     * 也不放 SharedPreferences：那是一份 XML，几十条记录就够把整个偏好文件撑大，
     * 而偏好会在构造 ViewModel 时同步读一次。
     */
    private val examFile = File(context.filesDir, "manual-exams.json")
    private val examListCodec = ListSerializer(Exam.serializer())
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * 偏好读取直接看「磁盘上实际是什么类型」，而不是让 `getString` / `getInt` 去强转。
     *
     * 原因：`getInt` 遇到存的是字符串会抛 ClassCastException，而 `Store` 的读取发生在
     * `TaskViewModel` 构造里 —— 一抛就是启动即崩，用户连设置页都进不去自救。
     * 同一把 key 在正常升级中不会改类型，但刷机迁移、降级安装、手工导入偏好都会造出
     * 这种数据；读不到就按缺省值处理，效果等同「这项没设置过」，最多丢一次偏好。
     */
    private fun str(key: String, def: String = ""): String = prefs.all[key] as? String ?: def

    private fun num(key: String, def: Long): Long = (prefs.all[key] as? Number)?.toLong() ?: def

    var cookie: String
        get() = str(KEY_COOKIE)
        set(value) = prefs.edit { putString(KEY_COOKIE, value) }

    val loggedIn: Boolean get() = cookie.contains("JSESSIONID")

    /**
     * 登录态被判失效过（教务返回未登录）。
     *
     * 单独记一个标记而不是靠「cookie 为空」推断：401 之后 cookie 已经清掉，
     * 但缓存数据还留着，重新打开 App 时要能认出「这是只读浏览」而不是「从没登录过」。
     * 登录成功或退出登录时清掉。
     */
    var sessionExpired: Boolean
        get() = num(KEY_EXPIRED, 0L) > 0L
        set(value) = prefs.edit { putLong(KEY_EXPIRED, if (value) System.currentTimeMillis() else 0L) }

    /**
     * 主题三件套。空字符串表示「还没迁移过」——由上层（[com.luolit.app.ui.TaskViewModel]）
     * 用 [legacyTheme] 翻译一次后写回来，这里只负责存取，不关心主题语义。
     */
    var themeMode: String
        get() = str(KEY_THEME_MODE)
        set(value) = prefs.edit { putString(KEY_THEME_MODE, value) }

    var themeLight: String
        get() = str(KEY_THEME_LIGHT)
        set(value) = prefs.edit { putString(KEY_THEME_LIGHT, value) }

    var themeDark: String
        get() = str(KEY_THEME_DARK)
        set(value) = prefs.edit { putString(KEY_THEME_DARK, value) }

    /** 旧版本唯一的一个 `theme` 字段，只用于一次性迁移。 */
    val legacyTheme: String?
        get() = prefs.all[KEY_THEME_LEGACY] as? String

    fun clearLegacyTheme() = prefs.edit { remove(KEY_THEME_LEGACY) }

    var fontScale: String
        get() = str(KEY_FONT, "Large")
        set(value) = prefs.edit { putString(KEY_FONT, value) }

    /** 竖屏 dock 外观（Classic / Capsule）。空串 = 没设置过，由上层回落经典。 */
    var dockStyle: String
        get() = str(KEY_DOCK)
        set(value) = prefs.edit { putString(KEY_DOCK, value) }

    /**
     * 触感反馈开关。
     *
     * 存 "on"/"off" 而不是布尔：偏好文件是公用的，读的时候只看「是不是明确写了 off」，
     * 这样升级前的老用户（没有这个 key）、以及被人手工改坏的值，都落到「开」而不是
     * 「静音」——反馈是默认体验，不该因为一个读不懂的值悄悄消失。
     */
    var haptics: Boolean
        get() = str(KEY_HAPTIC, "on") != "off"
        set(value) = prefs.edit { putString(KEY_HAPTIC, if (value) "on" else "off") }

    /**
     * 导航页面的排布：顺序与隐藏项，各存一行逗号分隔的名字。
     *
     * 存名字而不是下标：名字是对外语义（Route.name），删掉某页、调整枚举顺序都不会
     * 让老数据错位；下标会在任何一次枚举改动后把「考试」读到「成绩」上去。
     * 解析与合法性判断都在 NavLayout.parse 里，这里只管存取。
     */
    var navOrder: String
        get() = str(KEY_NAV_ORDER)
        set(value) = prefs.edit { putString(KEY_NAV_ORDER, value) }

    var navHidden: String
        get() = str(KEY_NAV_HIDDEN)
        set(value) = prefs.edit { putString(KEY_NAV_HIDDEN, value) }

    /** 概览页卡片的排布，格式与导航排布相同：逗号分隔的枚举名。 */
    var overviewOrder: String
        get() = str(KEY_OVERVIEW_ORDER)
        set(value) = prefs.edit { putString(KEY_OVERVIEW_ORDER, value) }

    var overviewHidden: String
        get() = str(KEY_OVERVIEW_HIDDEN)
        set(value) = prefs.edit { putString(KEY_OVERVIEW_HIDDEN, value) }

    var userName: String
        get() = str(KEY_NAME)
        set(value) = prefs.edit { putString(KEY_NAME, value) }

    var userId: String
        get() = str(KEY_ID)
        set(value) = prefs.edit { putString(KEY_ID, value) }

    var dataAt: Long
        get() = num(KEY_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_AT, value) }

    /**
     * 校园卡（一校通）单独一套登录态。
     *
     * **不和教务的 [cookie] 混存**：两边是不同的账号体系（教务是 JSESSIONID 直连，
     * 一校通是 CAS 认证），寿命也不同。混在一起的话，一边过期清 cookie 会把另一边带走 ——
     * 正好破坏「失效后仍可只读浏览」的兜底。
     *
     * 只存 cookie，**不存 CAS 密码**：密码比 cookie 敏感一档，为了省一次输入不值得落盘。
     * 过期就让用户重登一次。
     */
    var cardCookie: String
        get() = str(KEY_CARD_COOKIE)
        set(value) = prefs.edit { putString(KEY_CARD_COOKIE, value) }

    val cardBound: Boolean get() = cardCookie.contains("JSESSIONID")

    var cardBalance: String
        get() = str(KEY_CARD_BALANCE)
        set(value) = prefs.edit { putString(KEY_CARD_BALANCE, value) }

    var cardName: String
        get() = str(KEY_CARD_NAME)
        set(value) = prefs.edit { putString(KEY_CARD_NAME, value) }

    var cardNo: String
        get() = str(KEY_CARD_NO)
        set(value) = prefs.edit { putString(KEY_CARD_NO, value) }

    var cardDept: String
        get() = str(KEY_CARD_DEPT)
        set(value) = prefs.edit { putString(KEY_CARD_DEPT, value) }

    var cardValid: String
        get() = str(KEY_CARD_VALID)
        set(value) = prefs.edit { putString(KEY_CARD_VALID, value) }

    var cardAt: Long
        get() = num(KEY_CARD_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_CARD_AT, value) }

    /** 解绑：连同缓存下来的余额一起清，界面上不该留一个没人认领的数字。 */
    fun clearCard() {
        prefs.edit {
            remove(KEY_CARD_COOKIE)
            remove(KEY_CARD_BALANCE)
            remove(KEY_CARD_NAME)
            remove(KEY_CARD_NO)
            remove(KEY_CARD_DEPT)
            remove(KEY_CARD_VALID)
            remove(KEY_CARD_AT)
        }
    }

    private var snapshotSchema: Int
        get() = num(KEY_SCHEMA, 1L).toInt()
        set(value) = prefs.edit { putInt(KEY_SCHEMA, value) }

    fun readSnapshot(): Snapshot? {
        if (!dataFile.exists()) return null
        // 统计口径变更（v2：GPA 不再包含通识选修）后，旧快照里的派生统计不可信，
        // 直接丢弃让上层重新拉一次，避免升级后仍显示旧口径的 GPA。
        if (snapshotSchema < SCHEMA) return null
        return runCatching { json.decodeFromString<Snapshot>(dataFile.readText()) }.getOrNull()
    }

    fun writeSnapshot(snapshot: Snapshot) {
        runCatching { dataFile.writeText(json.encodeToString(Snapshot.serializer(), snapshot)) }
        snapshotSchema = SCHEMA
        dataAt = System.currentTimeMillis()
        userName = snapshot.user.name
        userId = snapshot.user.id
        com.luolit.app.widget.ScheduleWidget.refresh(context)
    }

    fun clearData() {
        runCatching { dataFile.delete() }
        prefs.edit { remove(KEY_AT) }
        com.luolit.app.widget.ScheduleWidget.refresh(context)
    }

    /** 手动添加的考试。文件坏了就当没有，不影响开屏。 */
    fun readManualExams(): List<Exam> {
        if (!examFile.exists()) return emptyList()
        return runCatching { json.decodeFromString(examListCodec, examFile.readText()) }
            .getOrDefault(emptyList())
            .map { it.copy(manual = true, id = it.id.ifBlank { "m${it.hashCode().toUInt()}" }) }
    }

    fun writeManualExams(list: List<Exam>) {
        runCatching { examFile.writeText(json.encodeToString(examListCodec, list)) }
    }

    fun clearCookie() {
        prefs.edit { remove(KEY_COOKIE) }
    }

    /**
     * 退出登录：只清账号相关的东西。
     *
     * 之前是 `prefs.edit { clear() }`，把主题和字号也一起清了 —— 退出一次登录，
     * 界面外观被打回默认，属于误伤设备偏好。
     */
    fun clearAll() {
        clearData()
        // 手动考试属于账号数据：换个人登录不该看见上一个人的专业课考试
        runCatching { examFile.delete() }
        // 校园卡也一样：退出登录后还留着余额，等于把上一个人的消费余额露给下一个人
        clearCard()
        prefs.edit {
            remove(KEY_COOKIE)
            remove(KEY_NAME)
            remove(KEY_ID)
            remove(KEY_AT)
            remove(KEY_SCHEMA)
            remove(KEY_EXPIRED)
        }
    }

    private companion object {
        /** 快照结构/派生统计口径的版本，改口径就 +1 让旧缓存失效。 */
        const val SCHEMA = 2
        const val KEY_COOKIE = "cookie"
        const val KEY_THEME_MODE = "themeMode"
        const val KEY_THEME_LIGHT = "themeLight"
        const val KEY_THEME_DARK = "themeDark"
        const val KEY_THEME_LEGACY = "theme"
        const val KEY_FONT = "fontScale"
        const val KEY_DOCK = "dockStyle"
        const val KEY_HAPTIC = "haptics"
        const val KEY_NAV_ORDER = "navOrder"
        const val KEY_NAV_HIDDEN = "navHidden"
        const val KEY_OVERVIEW_ORDER = "overviewOrder"
        const val KEY_OVERVIEW_HIDDEN = "overviewHidden"
        const val KEY_NAME = "userName"
        const val KEY_ID = "userId"
        const val KEY_AT = "dataAt"
        const val KEY_SCHEMA = "snapSchema"
        const val KEY_EXPIRED = "sessionExpired"
        const val KEY_CARD_COOKIE = "cardCookie"
        const val KEY_CARD_BALANCE = "cardBalance"
        const val KEY_CARD_NAME = "cardName"
        const val KEY_CARD_NO = "cardNo"
        const val KEY_CARD_DEPT = "cardDept"
        const val KEY_CARD_VALID = "cardValid"
        const val KEY_CARD_AT = "cardAt"
    }
}
