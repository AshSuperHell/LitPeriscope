package com.luolit.app.core.data.pref

import android.content.Context
import androidx.core.content.edit
import com.luolit.app.core.data.security.SyncSecret
import com.luolit.app.core.data.sync.SyncPrefs
import com.luolit.app.core.data.sync.WebDav

/**
 * 用户偏好：主题、字号、页面排布、提醒开关、WebDAV 配置。
 *
 * 与 [com.luolit.app.core.data.session.SessionStore] 的分界很简单：
 * **卸载重装后仍然希望保留的、且不涉及账号的**，归这里；登录凭据归那边；
 * 从服务器拉回来的余额、电费、课表归各自的缓存/仓库。
 *
 * 所有读取都走 [str] / [num] 的「看磁盘实际类型」策略，不用 `getString` / `getInt`
 * 直接强转 —— 那是启动路径上的类崩溃源：刷机迁移、降级安装、手工导入偏好都可能把
 * 同一个 key 写成另一种类型，强转会抛 ClassCastException，用户连设置页都进不去。
 */
class PreferenceStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun str(key: String, def: String = ""): String = prefs.all[key] as? String ?: def

    private fun num(key: String, def: Long): Long = (prefs.all[key] as? Number)?.toLong() ?: def

    /* ---- 外观 --------------------------------------------------------- */

    /** `system` / `light` / `dark`。空串表示还没迁移过，由界面用 [legacyTheme] 翻译一次后写回。 */
    var themeMode: String
        get() = str(KEY_THEME_MODE)
        set(value) = prefs.edit { putString(KEY_THEME_MODE, value) }

    /**
     * 界面**已经算好**的深浅结果，给桌面小组件用。
     *
     * 为什么不叫小组件自己去判断：小组件跑在主进程之外的后台渲染路径上，
     * `applicationContext.resources.configuration` 那份 `uiMode` 在这里不可靠 ——
     * 实测「跟随系统 + 系统深色」时它读到的是浅色，于是桌面卡片一直是白的，
     * 而显式选「深色」时又正常。差别只在「谁来判断系统深不深」这一句。
     *
     * 界面每次确定深浅（启动首帧、用户切模式、系统深浅变化）都会写一次，
     * 小组件只做一个 `== "dark"` 的判断，不再有自己的系统深浅逻辑。
     */
    var resolvedDark: Boolean
        get() = resolvedDarkOrNull ?: false
        set(value) = prefs.edit { putString(KEY_RESOLVED_DARK, if (value) "dark" else "light") }

    /**
     * 和 [resolvedDark] 同源，但没有值时返回 `null` 而不是 `false`。
     *
     * 小组件要能区分「界面说过是浅色」和「界面还没写过」：前者照办，后者得自己
     * 兜底算一次（比如进程只为渲染卡片而被拉起，界面根本没跑起来）。
     */
    val resolvedDarkOrNull: Boolean?
        get() = when (str(KEY_RESOLVED_DARK).trim().lowercase()) {
            "dark" -> true
            "light" -> false
            else -> null
        }

    var themeLight: String
        get() = str(KEY_THEME_LIGHT)
        set(value) = prefs.edit { putString(KEY_THEME_LIGHT, value) }

    var themeDark: String
        get() = str(KEY_THEME_DARK)
        set(value) = prefs.edit { putString(KEY_THEME_DARK, value) }

    /** 旧版唯一的 `theme` 字段，只用于一次性迁移。 */
    val legacyTheme: String?
        get() = prefs.all[KEY_THEME_LEGACY] as? String

    fun clearLegacyTheme() = prefs.edit { remove(KEY_THEME_LEGACY) }

    var fontScale: String
        get() = str(KEY_FONT, "Large")
        set(value) = prefs.edit { putString(KEY_FONT, value) }

    /** 竖屏 dock 外观（`Classic` / `Capsule`）。空串 = 没设置过，由界面回落经典。 */
    var dockStyle: String
        get() = str(KEY_DOCK)
        set(value) = prefs.edit { putString(KEY_DOCK, value) }

    /** 纯黑 AMOLED 深色模式，默认关。 */
    var amoled: Boolean
        get() = str(KEY_AMOLED) == "on"
        set(value) = prefs.edit { putString(KEY_AMOLED, if (value) "on" else "off") }

    /** 是否跟随壁纸动态取色，默认开。 */
    var dynamicColor: Boolean
        get() = str(KEY_DYNAMIC_COLOR, "on") != "off"
        set(value) = prefs.edit { putString(KEY_DYNAMIC_COLOR, if (value) "on" else "off") }

    /**
     * 触感反馈开关。
     *
     * 存 "on"/"off" 而不是布尔：读的时候只看「是不是明确写了 off」，
     * 这样没存过这个 key 的老用户、以及被手工改坏的值，都落到「开」——
     * 反馈是默认体验，不该因为一个读不懂的值悄悄消失。
     */
    var haptics: Boolean
        get() = str(KEY_HAPTIC, "on") != "off"
        set(value) = prefs.edit { putString(KEY_HAPTIC, if (value) "on" else "off") }

    /* ---- 课表 --------------------------------------------------------- */

    /** 竖屏默认视图：`week`（整周网格）/ `day`（单日时间轴）。 */
    var scheduleViewMode: String
        get() = str(KEY_SCHEDULE_VIEW, "week")
        set(value) = prefs.edit { putString(KEY_SCHEDULE_VIEW, value) }

    /** 周末无课时自动收起周末列（7 列变 5 列），默认关。 */
    var hideEmptyWeekend: Boolean
        get() = str(KEY_HIDE_WEEKEND) == "on"
        set(value) = prefs.edit { putString(KEY_HIDE_WEEKEND, if (value) "on" else "off") }

    /** 每周显示天数：5（默认）或 7。 */
    var scheduleDays: Int
        get() = if (str(KEY_SCHEDULE_DAYS, "5") == "7") 7 else 5
        set(value) = prefs.edit { putString(KEY_SCHEDULE_DAYS, if (value == 7) "7" else "5") }

    /* ---- 页面与卡片排布 ----------------------------------------------- */

    /**
     * 导航页面的顺序与隐藏项，各存一行逗号分隔的名字。
     *
     * 存名字而不是下标：名字是对外语义，删掉某页、调整枚举顺序都不会让老数据错位；
     * 下标会在任何一次枚举改动后把「考试」读到「成绩」上去。
     */
    var navOrder: String
        get() = str(KEY_NAV_ORDER)
        set(value) = prefs.edit { putString(KEY_NAV_ORDER, value) }

    var navHidden: String
        get() = str(KEY_NAV_HIDDEN)
        set(value) = prefs.edit { putString(KEY_NAV_HIDDEN, value) }

    /** 概览卡片的排布，格式与导航排布相同。 */
    var overviewOrder: String
        get() = str(KEY_OVERVIEW_ORDER)
        set(value) = prefs.edit { putString(KEY_OVERVIEW_ORDER, value) }

    var overviewHidden: String
        get() = str(KEY_OVERVIEW_HIDDEN)
        set(value) = prefs.edit { putString(KEY_OVERVIEW_HIDDEN, value) }

    /** 概览首行称呼：`real` = 真实姓名，`nick` = 昵称。 */
    var nameMode: String
        get() = str(KEY_NAME_MODE, "real")
        set(value) = prefs.edit { putString(KEY_NAME_MODE, value) }

    /** 昵称。空串 = 没设过，界面回落成「同学」。 */
    var nickname: String
        get() = str(KEY_NICKNAME)
        set(value) = prefs.edit { putString(KEY_NICKNAME, value) }

    /* ---- 定时刷新与提醒 ----------------------------------------------- */

    var autoEduRefreshOn: Boolean
        get() = str(KEY_AUTO_EDU_ON) == "on"
        set(value) = prefs.edit { putString(KEY_AUTO_EDU_ON, if (value) "on" else "off") }

    /** 间隔（分钟），限制在 15 分钟到 24 小时之间。 */
    var autoEduRefreshMinutes: Int
        get() = num(KEY_AUTO_EDU_MIN, 60L).toInt().coerceIn(15, 1440)
        set(value) = prefs.edit { putInt(KEY_AUTO_EDU_MIN, value.coerceIn(15, 1440)) }

    var autoEduRefreshAt: Long
        get() = num(KEY_AUTO_EDU_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_AUTO_EDU_AT, value) }

    var autoCardRefreshOn: Boolean
        get() = str(KEY_AUTO_CARD_ON) == "on"
        set(value) = prefs.edit { putString(KEY_AUTO_CARD_ON, if (value) "on" else "off") }

    var autoCardRefreshMinutes: Int
        get() = num(KEY_AUTO_CARD_MIN, 60L).toInt().coerceIn(15, 1440)
        set(value) = prefs.edit { putInt(KEY_AUTO_CARD_MIN, value.coerceIn(15, 1440)) }

    var autoCardRefreshAt: Long
        get() = num(KEY_AUTO_CARD_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_AUTO_CARD_AT, value) }

    var classReminderOn: Boolean
        get() = str(KEY_CLASS_REMINDER_ON) == "on"
        set(value) = prefs.edit { putString(KEY_CLASS_REMINDER_ON, if (value) "on" else "off") }

    /** 已提醒过的那节课，避免同节课重复通知。 */
    var lastClassReminderKey: String
        get() = str(KEY_CLASS_REMINDER_LAST_KEY)
        set(value) = prefs.edit { putString(KEY_CLASS_REMINDER_LAST_KEY, value) }

    var powerLowAlertOn: Boolean
        get() = str(KEY_POWER_LOW_ALERT_ON) == "on"
        set(value) = prefs.edit { putString(KEY_POWER_LOW_ALERT_ON, if (value) "on" else "off") }

    var powerLowAlertAt: Long
        get() = num(KEY_POWER_LOW_ALERT_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_POWER_LOW_ALERT_AT, value) }

    var keepAliveOn: Boolean
        get() = str(KEY_KEEP_ALIVE_ON) == "on"
        set(value) = prefs.edit { putString(KEY_KEEP_ALIVE_ON, if (value) "on" else "off") }

    var keepAliveLastAt: Long
        get() = num(KEY_KEEP_ALIVE_LAST_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_KEEP_ALIVE_LAST_AT, value) }

    var keepAliveNextAt: Long
        get() = num(KEY_KEEP_ALIVE_NEXT_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_KEEP_ALIVE_NEXT_AT, value) }

    var keepAliveLastSummary: String
        get() = str(KEY_KEEP_ALIVE_LAST_SUMMARY)
        set(value) = prefs.edit { putString(KEY_KEEP_ALIVE_LAST_SUMMARY, value) }

    var checkinReminderOn: Boolean
        get() = str(KEY_CHECKIN_REMINDER_ON) == "on"
        set(value) = prefs.edit { putString(KEY_CHECKIN_REMINDER_ON, if (value) "on" else "off") }

    var checkinReminderLastDate: String
        get() = str(KEY_CHECKIN_REMINDER_LAST_DATE)
        set(value) = prefs.edit { putString(KEY_CHECKIN_REMINDER_LAST_DATE, value) }

    /** 统一身份掉线时是否自动重登（遇动态验证码停手）。 */
    var ssoAutoLoginOn: Boolean
        get() = str(KEY_SSO_AUTO_LOGIN_ON) == "on"
        set(value) = prefs.edit { putString(KEY_SSO_AUTO_LOGIN_ON, if (value) "on" else "off") }

    /** 最近一次自动重登被熔断的原因（`dynamic_code` / `bad_credentials`）。 */
    var ssoAutoBlockedReason: String
        get() = str(KEY_SSO_AUTO_BLOCKED)
        set(value) = prefs.edit { putString(KEY_SSO_AUTO_BLOCKED, value) }

    var ssoAutoLastFailAt: Long
        get() = num(KEY_SSO_AUTO_FAIL_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_SSO_AUTO_FAIL_AT, value) }

    /* ---- WebDAV 同步（默认坚果云） ------------------------------------- */

    /** 服务器地址。默认值只在这里给，设置页展示的就是它。 */
    var davServer: String
        get() = str(KEY_DAV_SERVER, WebDav.JIANGUOYUN_URL)
        set(value) = prefs.edit { putString(KEY_DAV_SERVER, value) }

    var davDirectory: String
        get() = str(KEY_DAV_DIR, "/luolit")
        set(value) = prefs.edit { putString(KEY_DAV_DIR, value) }

    var davUser: String
        get() = str(KEY_DAV_USER)
        set(value) = prefs.edit { putString(KEY_DAV_USER, value) }

    var davFile: String
        get() = str(KEY_DAV_FILE, WebDav.DEFAULT_REMOTE_FILE)
        set(value) = prefs.edit { putString(KEY_DAV_FILE, value) }

    /**
     * 应用密码（坚果云「生成应用密码」那串，不是登录密码）。
     *
     * 落盘的是 [SyncSecret] 加密后的密文。加解密走 Keystore，第一次会调 KeyGenerator，
     * 比读字符串慢，所以只在设置页与同步时读写，不在启动路径上。
     */
    var davPassword: String
        get() = SyncSecret.decrypt(str(KEY_DAV_PASS))
        set(value) = prefs.edit { putString(KEY_DAV_PASS, SyncSecret.encrypt(value)) }

    /** 有没有存过应用密码（不解密就能判断，避免为了显示开关去动 Keystore）。 */
    val davHasPassword: Boolean get() = str(KEY_DAV_PASS).isNotEmpty()

    /**
     * 刷新成功后自动上传（默认开）。
     *
     * 缺省为开而不是「没存过就算关」：开关真正接线之前，只要配过网盘就每次刷新都上传，
     * 老用户盘上的这个 key 是空的。读成关会让他们的云端备份无声停掉。
     */
    var davAutoUpload: Boolean
        get() = str(KEY_DAV_AUTO_UP, "on") == "on"
        set(value) = prefs.edit { putString(KEY_DAV_AUTO_UP, if (value) "on" else "off") }

    /** 启动时本地没有快照就自动下载（默认开）。 */
    var davAutoDownload: Boolean
        get() = str(KEY_DAV_AUTO_DOWN, "on") == "on"
        set(value) = prefs.edit { putString(KEY_DAV_AUTO_DOWN, if (value) "on" else "off") }

    var davLastSyncAt: Long
        get() = num(KEY_DAV_LAST, 0L)
        set(value) = prefs.edit { putLong(KEY_DAV_LAST, value) }

    /**
     * 设备偏好的「版本时间」。
     *
     * 每次改主题、字号、dock、触感、页面/卡片排布都记一下，用来给同步包标 `prefAt`。
     * 不用于自动合并：偏好没有可靠的合并规则，只用来在界面上说「云端偏好是什么时候的」。
     */
    var prefAt: Long
        get() = num(KEY_PREF_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_PREF_AT, value) }

    /** 当前设备偏好的一份快照，供打包上传。密码字段不参与同步。 */
    fun exportPrefs(): SyncPrefs = SyncPrefs(
        themeMode = themeMode,
        themeLight = themeLight,
        themeDark = themeDark,
        fontScale = str(KEY_FONT, "Large"),
        dockStyle = dockStyle,
        haptics = hapticsRaw(),
        navOrder = navOrder,
        navHidden = navHidden,
        overviewOrder = overviewOrder,
        overviewHidden = overviewHidden,
        nameMode = nameMode,
        nickname = nickname,
        dynamicColor = str(KEY_DYNAMIC_COLOR),
        amoled = str(KEY_AMOLED),
        scheduleViewMode = str(KEY_SCHEDULE_VIEW),
        hideEmptyWeekend = str(KEY_HIDE_WEEKEND),
        scheduleDays = str(KEY_SCHEDULE_DAYS),
    )

    /**
     * 写回一份偏好。
     *
     * 空串表示「这份包没带这一项」，跳过而不是覆盖成空：否则旧版客户端上传的包
     * （没有某个新字段）会把新客户端上的设置清空。写完后同步 [prefAt]。
     */
    fun importPrefs(incoming: SyncPrefs) {
        if (incoming.isEmpty) return
        prefs.edit {
            if (incoming.themeMode.isNotBlank()) putString(KEY_THEME_MODE, incoming.themeMode)
            if (incoming.themeLight.isNotBlank()) putString(KEY_THEME_LIGHT, incoming.themeLight)
            if (incoming.themeDark.isNotBlank()) putString(KEY_THEME_DARK, incoming.themeDark)
            if (incoming.fontScale.isNotBlank()) putString(KEY_FONT, incoming.fontScale)
            if (incoming.dockStyle.isNotBlank()) putString(KEY_DOCK, incoming.dockStyle)
            if (incoming.haptics.isNotBlank()) putString(KEY_HAPTIC, incoming.haptics)
            if (incoming.navOrder.isNotBlank()) putString(KEY_NAV_ORDER, incoming.navOrder)
            if (incoming.navHidden.isNotBlank()) putString(KEY_NAV_HIDDEN, incoming.navHidden)
            if (incoming.overviewOrder.isNotBlank()) putString(KEY_OVERVIEW_ORDER, incoming.overviewOrder)
            if (incoming.overviewHidden.isNotBlank()) putString(KEY_OVERVIEW_HIDDEN, incoming.overviewHidden)
            if (incoming.nameMode.isNotBlank()) putString(KEY_NAME_MODE, incoming.nameMode)
            // 昵称允许空串（用户清空 = 回到「同学」），但按「不带这一项」判断与其他字段一致
            if (incoming.nickname.isNotBlank()) putString(KEY_NICKNAME, incoming.nickname)
            if (incoming.dynamicColor.isNotBlank()) putString(KEY_DYNAMIC_COLOR, incoming.dynamicColor)
            if (incoming.amoled.isNotBlank()) putString(KEY_AMOLED, incoming.amoled)
            if (incoming.scheduleViewMode.isNotBlank()) putString(KEY_SCHEDULE_VIEW, incoming.scheduleViewMode)
            if (incoming.hideEmptyWeekend.isNotBlank()) putString(KEY_HIDE_WEEKEND, incoming.hideEmptyWeekend)
            if (incoming.scheduleDays.isNotBlank()) putString(KEY_SCHEDULE_DAYS, incoming.scheduleDays)
        }
        prefAt = System.currentTimeMillis()
    }

    /**
     * 触感的原始存储值。
     *
     * [haptics] 读出来是布尔且默认开，回写时不能把「没设置过」变成显式的 "on"/"off"——
     * 那会让设备偏好永远与同步包「不同」，每次下载都弹冲突确认。
     */
    private fun hapticsRaw(): String = str(KEY_HAPTIC)

    /**
     * 退出登录时重置的偏好。
     *
     * 这些开关依赖账号（定时刷新要有人可刷、上课提醒要有课表、自动重登要有凭证），
     * 换个人登录时留着会按上一个人的节奏继续跑。主题、字号、页面排布属于设备，不动。
     */
    fun resetSessionScoped() {
        prefs.edit {
            remove(KEY_AUTO_EDU_ON)
            remove(KEY_AUTO_EDU_MIN)
            remove(KEY_AUTO_EDU_AT)
            remove(KEY_AUTO_CARD_ON)
            remove(KEY_AUTO_CARD_MIN)
            remove(KEY_AUTO_CARD_AT)
            remove(KEY_CLASS_REMINDER_LAST_KEY)
            remove(KEY_POWER_LOW_ALERT_AT)
            remove(KEY_KEEP_ALIVE_LAST_AT)
            remove(KEY_KEEP_ALIVE_NEXT_AT)
            remove(KEY_KEEP_ALIVE_LAST_SUMMARY)
            remove(KEY_CHECKIN_REMINDER_ON)
            remove(KEY_SSO_AUTO_LOGIN_ON)
            remove(KEY_SSO_AUTO_BLOCKED)
            remove(KEY_SSO_AUTO_FAIL_AT)
        }
    }

    /** 清掉 WebDAV 配置（保留服务器地址：那是设备配置，退出登录不清）。 */
    fun clearDav() {
        prefs.edit {
            remove(KEY_DAV_USER)
            remove(KEY_DAV_FILE)
            remove(KEY_DAV_PASS)
            remove(KEY_DAV_AUTO_UP)
            remove(KEY_DAV_AUTO_DOWN)
            remove(KEY_DAV_LAST)
        }
    }

    private companion object {
        /** 与旧版共用同一个文件，老用户的偏好不需要迁移就能读到。 */
        const val FILE = "litkb"
        const val KEY_THEME_MODE = "themeMode"
        /** 界面算好的深浅结果（"dark" / "light"），只给小组件读，见 [resolvedDark]。 */
        const val KEY_RESOLVED_DARK = "resolvedDark"
        const val KEY_THEME_LIGHT = "themeLight"
        const val KEY_THEME_DARK = "themeDark"
        const val KEY_THEME_LEGACY = "theme"
        const val KEY_FONT = "fontScale"
        const val KEY_DOCK = "dockStyle"
        const val KEY_AMOLED = "amoled"
        const val KEY_HAPTIC = "haptics"
        const val KEY_DYNAMIC_COLOR = "dynamicColor"
        const val KEY_SCHEDULE_VIEW = "scheduleViewMode"
        const val KEY_HIDE_WEEKEND = "hideEmptyWeekend"
        const val KEY_SCHEDULE_DAYS = "scheduleDays"
        const val KEY_NAV_ORDER = "navOrder"
        const val KEY_NAV_HIDDEN = "navHidden"
        const val KEY_OVERVIEW_ORDER = "overviewOrder"
        const val KEY_OVERVIEW_HIDDEN = "overviewHidden"
        const val KEY_NAME_MODE = "nameMode"
        const val KEY_NICKNAME = "nickname"
        const val KEY_AUTO_EDU_ON = "autoEduRefreshOn"
        const val KEY_AUTO_EDU_MIN = "autoEduRefreshMinutes"
        const val KEY_AUTO_EDU_AT = "autoEduRefreshAt"
        const val KEY_AUTO_CARD_ON = "autoCardRefreshOn"
        const val KEY_AUTO_CARD_MIN = "autoCardRefreshMinutes"
        const val KEY_AUTO_CARD_AT = "autoCardRefreshAt"
        const val KEY_CLASS_REMINDER_ON = "classReminderOn"
        const val KEY_CLASS_REMINDER_LAST_KEY = "classReminderLastKey"
        const val KEY_POWER_LOW_ALERT_ON = "powerLowAlertOn"
        const val KEY_POWER_LOW_ALERT_AT = "powerLowAlertAt"
        const val KEY_KEEP_ALIVE_ON = "keepAliveOn"
        const val KEY_KEEP_ALIVE_LAST_AT = "keepAliveLastAt"
        const val KEY_KEEP_ALIVE_NEXT_AT = "keepAliveNextAt"
        const val KEY_KEEP_ALIVE_LAST_SUMMARY = "keepAliveLastSummary"
        const val KEY_CHECKIN_REMINDER_ON = "checkinReminderOn"
        const val KEY_CHECKIN_REMINDER_LAST_DATE = "checkinReminderLastDate"
        const val KEY_SSO_AUTO_LOGIN_ON = "ssoAutoLoginOn"
        const val KEY_SSO_AUTO_BLOCKED = "ssoAutoBlockedReason"
        const val KEY_SSO_AUTO_FAIL_AT = "ssoAutoLastFailAt"
        const val KEY_DAV_SERVER = "davServer"
        const val KEY_DAV_DIR = "davDirectory"
        const val KEY_DAV_USER = "davUser"
        const val KEY_DAV_FILE = "davFile"
        const val KEY_DAV_PASS = "davPassword"
        const val KEY_DAV_AUTO_UP = "davAutoUpload"
        const val KEY_DAV_AUTO_DOWN = "davAutoDownload"
        const val KEY_DAV_LAST = "davLastSyncAt"
        const val KEY_PREF_AT = "prefAt"
    }
}
