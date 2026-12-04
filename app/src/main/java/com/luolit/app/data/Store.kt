package com.luolit.app.data

import android.content.Context
import androidx.core.content.edit
import com.luolit.app.core.data.FileSnapshotStorage
import com.luolit.app.core.model.Exam
import com.luolit.app.core.model.Snapshot
import java.io.File
import java.time.LocalDate
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import com.luolit.app.core.data.campus.XsfwService
import com.luolit.app.core.data.campus.ZhydService
import com.luolit.app.core.data.campus.PowerForecast
import com.luolit.app.core.data.campus.PowerSample
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.sync.WebDav
import com.luolit.app.core.data.sync.SyncCard
import com.luolit.app.core.data.sync.SyncPrefs

/**
 * 应用私有存储。
 *
 * 登录态 Cookie 单独放在一个不是备份范围内的文件里；课表快照可能有几十 KB，
 * 用文件存而不是 SharedPreferences，避免在主线程做一次大字符串解析。
 *
 * 快照文件的具体读写与统计重算由 `:core:data` 的 `FileSnapshotStorage` 负责，
 * 这里保留 schema 校验、账号信息和偏好，作为其他业务迁移前的兼容门面。
 */
class Store(private val context: Context) {

    private val prefs = context.getSharedPreferences("litkb", Context.MODE_PRIVATE)

    /**
     * 手动添加的考试单独一个文件。
     *
     * 不放进快照：快照每次刷新都被整份覆盖，手动记录混进去必然被冲掉。
     * 也不放 SharedPreferences：那是一份 XML，几十条记录就够把整个偏好文件撑大，
     * 而偏好会在构造 ViewModel 时同步读一次。
     */
    private val examFile = File(context.filesDir, "manual-exams.json")
    private val examListCodec = ListSerializer(Exam.serializer())
    private val powerHistoryFile = File(context.filesDir, "power-history.json")
    private val powerHistoryCodec = ListSerializer(PowerSample.serializer())
    private val powerDailyFile = File(context.filesDir, "power-daily.json")
    private val powerDailyCodec = ListSerializer(ZhydService.DailyUsage.serializer())
    private val powerDevicesCodec = ListSerializer(ZhydService.PowerDevice.serializer())
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val snapshotStorage = FileSnapshotStorage(File(context.filesDir, "snapshot.json"), json)

    /** 给需要 Context 的协作者用（例如 OCR 读 assets）；只取 applicationContext。 */
    val appContext: Context get() = context.applicationContext

    /** 自动登录用的学号/密码（Keystore 加密）。教务与统一身份各存一份。 */
    val secrets by lazy { SecretStore(context) }

    init {
        AuthLog.attach(context)
    }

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

    /** 界面风格（M3E / Neo）。默认 M3E（Material 3 Expressive）。 */
    var uiStyle: String
        get() = str(KEY_UI_STYLE, "M3E")
        set(value) = prefs.edit { putString(KEY_UI_STYLE, value) }

    /** 是否跟随 Android 12+ 壁纸动态取色（Material You），默认开。 */
    var dynamicColor: Boolean
        get() = str(KEY_DYNAMIC_COLOR, "on") != "off"
        set(value) = prefs.edit { putString(KEY_DYNAMIC_COLOR, if (value) "on" else "off") }

    /** 关闭动态取色（或 Android 12 以下）时使用的种子色板名。 */
    var seedColor: String
        get() = str(KEY_SEED_COLOR, "GoogleBlue")
        set(value) = prefs.edit { putString(KEY_SEED_COLOR, value) }

    /** 纯黑 AMOLED 深色模式，默认关。 */
    var amoled: Boolean
        get() = str(KEY_AMOLED) == "on"
        set(value) = prefs.edit { putString(KEY_AMOLED, if (value) "on" else "off") }

    /** 课表竖屏默认视图：week（整周网格） / day（单日时间轴）。 */
    var scheduleViewMode: String
        get() = str(KEY_SCHEDULE_VIEW, "week")
        set(value) = prefs.edit { putString(KEY_SCHEDULE_VIEW, value) }

    /** 整周网格在该周周末无课时自动收起周末列（7 列变 5 列），默认关。 */
    var hideEmptyWeekend: Boolean
        get() = str(KEY_HIDE_WEEKEND) == "on"
        set(value) = prefs.edit { putString(KEY_HIDE_WEEKEND, if (value) "on" else "off") }

    /** 课表每周显示天数：5（周一至周五，默认）或 7（含周末）。 */
    var scheduleDays: Int
        get() = if (str(KEY_SCHEDULE_DAYS, "5") == "7") 7 else 5
        set(value) = prefs.edit { putString(KEY_SCHEDULE_DAYS, if (value == 7) "7" else "5") }

    /* ---- 定时刷新（教务 / 统一身份各一套） ---------------------------- */

    /**
     * 教务定时刷新。
     *
     * 只在进程活着时跑：没有 WorkManager，进程被杀就停。重新启动时用 [autoEduRefreshAt]
     * 和系统时间比一次，超过一个间隔就补刷 —— 这正是用户要的「记录开关时间再比较」。
     */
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

    /** 统一身份账户（校园卡）定时刷新，语义同上。 */
    var autoCardRefreshOn: Boolean
        get() = str(KEY_AUTO_CARD_ON) == "on"
        set(value) = prefs.edit { putString(KEY_AUTO_CARD_ON, if (value) "on" else "off") }

    var autoCardRefreshMinutes: Int
        get() = num(KEY_AUTO_CARD_MIN, 60L).toInt().coerceIn(15, 1440)
        set(value) = prefs.edit { putInt(KEY_AUTO_CARD_MIN, value.coerceIn(15, 1440)) }

    var autoCardRefreshAt: Long
        get() = num(KEY_AUTO_CARD_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_AUTO_CARD_AT, value) }

    /* ---- 提醒与后台保活探针 ------------------------------------------ */

    var classReminderOn: Boolean
        get() = str(KEY_CLASS_REMINDER_ON) == "on"
        set(value) = prefs.edit { putString(KEY_CLASS_REMINDER_ON, if (value) "on" else "off") }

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

    /* ---- 智能查寝（xsfw.sec.lit.edu.cn） ----------------------------- */

    var xsfwCookie: String
        get() = str(KEY_XSFW_COOKIE)
        set(value) = prefs.edit { putString(KEY_XSFW_COOKIE, value) }

    val xsfwBound: Boolean get() = XsfwService.hasSession(xsfwCookie)

    var checkinReminderOn: Boolean
        get() = str(KEY_CHECKIN_REMINDER_ON) == "on"
        set(value) = prefs.edit { putString(KEY_CHECKIN_REMINDER_ON, if (value) "on" else "off") }

    var checkinReminderLastDate: String
        get() = str(KEY_CHECKIN_REMINDER_LAST_DATE)
        set(value) = prefs.edit { putString(KEY_CHECKIN_REMINDER_LAST_DATE, value) }

    var checkinLastDate: String
        get() = str(KEY_CHECKIN_LAST_DATE)
        set(value) = prefs.edit { putString(KEY_CHECKIN_LAST_DATE, value) }

    var checkinLastStatus: String
        get() = str(KEY_CHECKIN_LAST_STATUS)
        set(value) = prefs.edit { putString(KEY_CHECKIN_LAST_STATUS, value) }

    var checkinLastAt: Long
        get() = num(KEY_CHECKIN_LAST_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_CHECKIN_LAST_AT, value) }

    fun clearCheckin() {
        prefs.edit {
            remove(KEY_XSFW_COOKIE)
            remove(KEY_CHECKIN_REMINDER_LAST_DATE)
            remove(KEY_CHECKIN_LAST_DATE)
            remove(KEY_CHECKIN_LAST_STATUS)
            remove(KEY_CHECKIN_LAST_AT)
        }
    }

    /** 统一身份掉线时是否自动填入保存的账号密码并尝试过滑块重登（遇动态验证码停手）。 */
    var ssoAutoLoginOn: Boolean
        get() = str(KEY_SSO_AUTO_LOGIN_ON) == "on"
        set(value) = prefs.edit { putString(KEY_SSO_AUTO_LOGIN_ON, if (value) "on" else "off") }

    /** 最近一次统一身份自动重登触发风控/错误而被熔断的原因（如 dynamic_code / bad_credentials）。 */
    var ssoAutoBlockedReason: String
        get() = str(KEY_SSO_AUTO_BLOCKED)
        set(value) = prefs.edit { putString(KEY_SSO_AUTO_BLOCKED, value) }

    var ssoAutoLastFailAt: Long
        get() = num(KEY_SSO_AUTO_FAIL_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_SSO_AUTO_FAIL_AT, value) }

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

    /**
     * 概览页首行的称呼方式：`real` = 教务里的真实姓名，`nick` = 用户自己写的昵称。
     *
     * 存字符串而不是布尔：将来若要多一种称呼方式（比如「学号」），老数据仍然读得懂，
     * 读不懂的值也只会掉回默认，不会崩在启动路径上。
     */
    var nameMode: String
        get() = str(KEY_NAME_MODE, "real")
        set(value) = prefs.edit { putString(KEY_NAME_MODE, value) }

    /** 概览页昵称。空串 = 没设过，界面上回落成「同学」。 */
    var nickname: String
        get() = str(KEY_NICKNAME)
        set(value) = prefs.edit { putString(KEY_NICKNAME, value) }

    /* ---- WebDAV 同步（默认坚果云） ------------------------------------- */

    /**
     * 同步用的服务器地址，默认是坚果云的 WebDAV 入口。
     *
     * 默认值**只在这里给**：设置页展示的就是这个值，用户改成别的网盘当然也可以 ——
     * 协议只用标准 WebDAV 的 PUT/GET/PROPFIND/MKCOL，没有坚果云专有的字段。
     */
    var davServer: String
        get() = str(KEY_DAV_SERVER, WebDav.JIANGUOYUN_URL)
        set(value) = prefs.edit { putString(KEY_DAV_SERVER, value) }

    /** 网盘上的目录。用户自己的目录名（坚果云建议单独开一个同步目录）。 */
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
     * 落盘的是 [SyncSecret] 加密后的密文。线程 note：加解密走 Keystore，第一次会调用
     * KeyGenerator，比读一个字符串慢，所以只在设置页读写时发生，不在启动路径上——
     * 上传/下载时由 ViewModel 在 IO 线程读一次。
     */
    var davPassword: String
        get() = SyncSecret.decrypt(str(KEY_DAV_PASS))
        set(value) = prefs.edit { putString(KEY_DAV_PASS, SyncSecret.encrypt(value)) }

    /** 有没有存过应用密码（不用解密就能判断，避免为了显示开关去动 Keystore）。 */
    val davHasPassword: Boolean get() = str(KEY_DAV_PASS).isNotEmpty()

    /**
     * 刷新成功后自动上传（默认开）。
     *
     * 缺省为开、而不是「没存过就算关」：开关真正接线之前，只要配过网盘就**每次刷新都上传**，
     * 老用户盘上的这份 key 是空的。若把「没设置过」读成关，升级后他们的云端备份会
     * 无声无息地停掉。只有用户显式关过（存了 "off"）才不上传。
     */
    var davAutoUpload: Boolean
        get() = str(KEY_DAV_AUTO_UP, "on") == "on"
        set(value) = prefs.edit { putString(KEY_DAV_AUTO_UP, if (value) "on" else "off") }

    /** 启动时若本地没有快照，自动下载（默认开——新机器第一次打开就能看到课表）。 */
    var davAutoDownload: Boolean
        get() = str(KEY_DAV_AUTO_DOWN, "on") == "on"
        set(value) = prefs.edit { putString(KEY_DAV_AUTO_DOWN, if (value) "on" else "off") }

    /** 上一次成功同步的时刻，界面用来显示「刚才同步过」。 */
    var davLastSyncAt: Long
        get() = num(KEY_DAV_LAST, 0L)
        set(value) = prefs.edit { putLong(KEY_DAV_LAST, value) }

    /**
     * 设备偏好的「版本时间」。
     *
     * 每次改主题、字号、dock、触感、页面/卡片排布都记一下，用来给同步包标
     * `prefAt`。**不用于自动合并**：偏好没有可靠的合并规则，只用来在界面上说
     * 「云端偏好是什么时候的」。
     */
    var prefAt: Long
        get() = num(KEY_PREF_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_PREF_AT, value) }

    /** 当前设备偏好的一份快照，供打包上传。 */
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
        uiStyle = str(KEY_UI_STYLE),
        dynamicColor = str(KEY_DYNAMIC_COLOR),
        seedColor = str(KEY_SEED_COLOR),
        amoled = str(KEY_AMOLED),
        scheduleViewMode = str(KEY_SCHEDULE_VIEW),
        hideEmptyWeekend = str(KEY_HIDE_WEEKEND),
        scheduleDays = str(KEY_SCHEDULE_DAYS),
    )

    /**
     * 写回一份偏好。
     *
     * 空串表示「这份包没带这一项」，**跳过而不是覆盖成空**：否则旧版客户端上传的包
     * （没有某个新字段）会把新客户端上的设置清空。写完后同步 `prefAt`。
     */
    fun importPrefs(incoming: SyncPrefs) {
        if (incoming.isEmpty) return
        // 参数名不能叫 prefs：成员 prefs（SharedPreferences）会被参数遮蔽，
        // 这里真实想调的是成员上的 edit {}，遮蔽后编译器会去找 SyncPrefs.edit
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
            // 昵称允许是空串（用户清空 = 回到「同学」），所以它按「不带这一项」判断：
            // 空串跳过，与其它字段一致；要清空请显式改称呼方式。
            if (incoming.nickname.isNotBlank()) putString(KEY_NICKNAME, incoming.nickname)
            if (incoming.uiStyle.isNotBlank()) putString(KEY_UI_STYLE, incoming.uiStyle)
            if (incoming.dynamicColor.isNotBlank()) putString(KEY_DYNAMIC_COLOR, incoming.dynamicColor)
            if (incoming.seedColor.isNotBlank()) putString(KEY_SEED_COLOR, incoming.seedColor)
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
     * [haptics] 读出来是布尔且默认开，回写时不能把「没设置过」变成显式的 "on" 或 "off"——
     * 那会让设备偏好永远与同步包「不同」，每次下载都弹冲突确认。
     */
    private fun hapticsRaw(): String = str(KEY_HAPTIC)

    /** 校园卡余额的导出（不含 cookie）。 */
    fun exportCard(): SyncCard = SyncCard(
        balance = cardBalance,
        name = cardName,
        cardNo = cardNo,
        department = cardDept,
        validUntil = cardValid,
        at = cardAt,
    )

    /** 导入余额：只写显示信息，**不碰 cardCookie**——凭据不跨设备。 */
    fun importCard(card: SyncCard) {
        cardBalance = card.balance
        cardName = card.name
        cardNo = card.cardNo
        cardDept = card.department
        cardValid = card.validUntil
        cardAt = card.at
    }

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

    /**
     * 「这个设备上绑过校园卡」的持久标记。
     *
     * 判定刷新成败时不能用「当前有没有 cookie」：一卡通失效后 cookie 被清掉，
     * 下次刷新 `hasCard=false`，失效的账户就被当成「没登录」排除在判定外，
     * 结果只剩教务一个账户在算分，一卡通失效的事被对勾盖住了。
     * 绑过一次就置 true；解绑（[clearCard]）或完全退出才清。
     */
    var cardEverBound: Boolean
        get() = str(KEY_CARD_EVER_BOUND) == "on"
        set(value) = prefs.edit { putString(KEY_CARD_EVER_BOUND, if (value) "on" else "off") }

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

    var cardWaterOpenId: String
        get() = str(KEY_CARD_WATER_OPENID)
        set(value) = prefs.edit { putString(KEY_CARD_WATER_OPENID, value) }

    var cardAt: Long
        get() = num(KEY_CARD_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_CARD_AT, value) }

    /* ---- 澡堂预约（ecard.lit.edu.cn/bathroom） ----------------------- */

    var bathDefaultCode: String
        get() = str(KEY_BATH_DEFAULT_CODE)
        set(value) = prefs.edit { putString(KEY_BATH_DEFAULT_CODE, value) }

    var bathLastCode: String
        get() = str(KEY_BATH_LAST_CODE)
        set(value) = prefs.edit { putString(KEY_BATH_LAST_CODE, value) }

    var bathActiveCode: String
        get() = str(KEY_BATH_ACTIVE_CODE)
        set(value) = prefs.edit { putString(KEY_BATH_ACTIVE_CODE, value) }

    var bathActiveRoom: String
        get() = str(KEY_BATH_ACTIVE_ROOM)
        set(value) = prefs.edit { putString(KEY_BATH_ACTIVE_ROOM, value) }

    var bathActiveRoomCode: String
        get() = str(KEY_BATH_ACTIVE_ROOM_CODE)
        set(value) = prefs.edit { putString(KEY_BATH_ACTIVE_ROOM_CODE, value) }

    var bathActiveSlot: String
        get() = str(KEY_BATH_ACTIVE_SLOT)
        set(value) = prefs.edit { putString(KEY_BATH_ACTIVE_SLOT, value) }

    var bathActiveDate: String
        get() = str(KEY_BATH_ACTIVE_DATE)
        set(value) = prefs.edit { putString(KEY_BATH_ACTIVE_DATE, value) }

    var bathActiveOrderNo: String
        get() = str(KEY_BATH_ACTIVE_ORDER_NO)
        set(value) = prefs.edit { putString(KEY_BATH_ACTIVE_ORDER_NO, value) }

    var bathLastAt: Long
        get() = num(KEY_BATH_LAST_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_BATH_LAST_AT, value) }

    fun clearBath() {
        prefs.edit {
            remove(KEY_BATH_DEFAULT_CODE)
            remove(KEY_BATH_LAST_CODE)
            remove(KEY_BATH_ACTIVE_CODE)
            remove(KEY_BATH_ACTIVE_ROOM)
            remove(KEY_BATH_ACTIVE_ROOM_CODE)
            remove(KEY_BATH_ACTIVE_SLOT)
            remove(KEY_BATH_ACTIVE_DATE)
            remove(KEY_BATH_ACTIVE_ORDER_NO)
            remove(KEY_BATH_LAST_AT)
        }
    }

    /* ---- 寝室电费（智慧用电） ------------------------------------------ */

    /**
     * 电费站的会话。
     *
     * 它不是单独登录来的：用统一身份认证的 CAS 会话换一张 ticket 才有，所以和
     * [cardCookie] 同源、但**分开存** —— 电费的 JSESSIONID 一过期，回调一次
     * CAS 就能续，不该连校园卡的余额一起判失效。
     */
    var zhydCookie: String
        get() = str(KEY_ZHYD_COOKIE)
        set(value) = prefs.edit { putString(KEY_ZHYD_COOKIE, value) }

    val zhydBound: Boolean get() = zhydCookie.contains("JSESSIONID")

    var powerBuilding: String
        get() = str(KEY_POWER_BUILDING)
        set(value) = prefs.edit { putString(KEY_POWER_BUILDING, value) }

    var powerRoom: String
        get() = str(KEY_POWER_ROOM)
        set(value) = prefs.edit { putString(KEY_POWER_ROOM, value) }

    var powerKwh: String
        get() = str(KEY_POWER_KWH)
        set(value) = prefs.edit { putString(KEY_POWER_KWH, value) }

    var powerMoney: String
        get() = str(KEY_POWER_MONEY)
        set(value) = prefs.edit { putString(KEY_POWER_MONEY, value) }

    var powerSubsidy: String
        get() = str(KEY_POWER_SUBSIDY)
        set(value) = prefs.edit { putString(KEY_POWER_SUBSIDY, value) }

    var powerSubsidyMoney: String
        get() = str(KEY_POWER_SUBSIDY_MONEY)
        set(value) = prefs.edit { putString(KEY_POWER_SUBSIDY_MONEY, value) }

    var powerAt: Long
        get() = num(KEY_POWER_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_POWER_AT, value) }

    var powerDailyAt: Long
        get() = num(KEY_POWER_DAILY_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_POWER_DAILY_AT, value) }

    var powerDailyRoom: String
        get() = str(KEY_POWER_DAILY_ROOM)
        set(value) = prefs.edit { putString(KEY_POWER_DAILY_ROOM, value) }

    private var powerDailySchema: Int
        get() = num(KEY_POWER_DAILY_SCHEMA, 1L).toInt()
        set(value) = prefs.edit { putInt(KEY_POWER_DAILY_SCHEMA, value) }

    /** 清掉电费会话与缓存数字：解绑统一身份 / 完全退出时用。 */
    fun clearPower() {
        runCatching { powerHistoryFile.delete() }
        runCatching { powerDailyFile.delete() }
        prefs.edit {
            remove(KEY_ZHYD_COOKIE)
            remove(KEY_POWER_BUILDING)
            remove(KEY_POWER_ROOM)
            remove(KEY_POWER_DEVICES)
            remove(KEY_POWER_KWH)
            remove(KEY_POWER_MONEY)
            remove(KEY_POWER_SUBSIDY)
            remove(KEY_POWER_SUBSIDY_MONEY)
            remove(KEY_POWER_AT)
            remove(KEY_POWER_DAILY_AT)
            remove(KEY_POWER_DAILY_ROOM)
            remove(KEY_POWER_DAILY_SCHEMA)
            remove(KEY_POWER_LOW_ALERT_AT)
        }
    }

    fun readPowerDevices(): List<ZhydService.PowerDevice> =
        runCatching { json.decodeFromString(powerDevicesCodec, str(KEY_POWER_DEVICES, "[]")) }
            .getOrDefault(emptyList())

    fun writePowerDevices(list: List<ZhydService.PowerDevice>) = prefs.edit {
        putString(KEY_POWER_DEVICES, json.encodeToString(powerDevicesCodec, list))
    }

    fun readPowerDaily(): List<ZhydService.DailyUsage> {
        if (!powerDailyFile.exists()) return emptyList()
        val list = runCatching { json.decodeFromString(powerDailyCodec, powerDailyFile.readText()) }
            .getOrDefault(emptyList())
        if (powerDailySchema < POWER_DAILY_SCHEMA) {
            if (list.isNotEmpty()) {
                val migrated = list.map { item ->
                    val shifted = runCatching { LocalDate.parse(item.date).minusDays(1).toString() }
                        .getOrDefault(item.date)
                    item.copy(date = shifted)
                }
                runCatching { powerDailyFile.writeText(json.encodeToString(powerDailyCodec, migrated)) }
                powerDailySchema = POWER_DAILY_SCHEMA
                return migrated
            }
            powerDailySchema = POWER_DAILY_SCHEMA
        }
        return list
    }

    fun writePowerDaily(
        list: List<ZhydService.DailyUsage>,
        room: String = "",
        at: Long = System.currentTimeMillis(),
    ) {
        runCatching { powerDailyFile.writeText(json.encodeToString(powerDailyCodec, list)) }
        powerDailySchema = POWER_DAILY_SCHEMA
        if (list.isNotEmpty()) {
            powerDailyAt = at
            if (room.isNotBlank()) powerDailyRoom = room
        }
    }

    fun readPowerHistory(): List<PowerSample> {
        if (!powerHistoryFile.exists()) return emptyList()
        return runCatching { json.decodeFromString(powerHistoryCodec, powerHistoryFile.readText()) }
            .getOrDefault(emptyList())
    }

    fun recordPowerSample(info: ZhydService.PowerInfo, at: Long): List<PowerSample> {
        val kwh = info.kwh.trim().toDoubleOrNull() ?: return readPowerHistory()
        val money = info.money.trim().toDoubleOrNull()
        val updated = PowerForecast.appendSample(
            readPowerHistory(),
            PowerSample(at = at, kwh = kwh, money = money, room = info.room),
        )
        runCatching { powerHistoryFile.writeText(json.encodeToString(powerHistoryCodec, updated)) }
        return updated
    }

    /**
     * 提交给 CAS 的浏览器指纹：32 位小写十六进制，固定不变。
     *
     * 服务端按它区分"同一台设备"，每次登录都变会被当成异常设备；
     * 首次使用时生成一次后落盘，退出登录也不清（它描述的是设备，不是账号）。
     */
    val casFingerprint: String
        get() = str(KEY_CAS_FINGERPRINT).ifBlank {
            val random = java.security.SecureRandom()
            val value = buildString(32) {
                repeat(32) { append("0123456789abcdef"[random.nextInt(16)]) }
            }
            prefs.edit { putString(KEY_CAS_FINGERPRINT, value) }
            value
        }

    /** 解绑：连同缓存下来的余额一起清，界面上不该留一个没人认领的数字。 */
    fun clearCard() {
        clearBath()
        prefs.edit {
            remove(KEY_CARD_COOKIE)
            remove(KEY_CARD_EVER_BOUND)
            remove(KEY_CARD_BALANCE)
            remove(KEY_CARD_NAME)
            remove(KEY_CARD_NO)
            remove(KEY_CARD_DEPT)
            remove(KEY_CARD_VALID)
            remove(KEY_CARD_WATER_OPENID)
            remove(KEY_CARD_AT)
            remove(KEY_SSO_AUTO_BLOCKED)
            remove(KEY_SSO_AUTO_FAIL_AT)
        }
    }

    private var snapshotSchema: Int
        get() = num(KEY_SCHEMA, 1L).toInt()
        set(value) = prefs.edit { putInt(KEY_SCHEMA, value) }

    fun readSnapshot(): Snapshot? {
        if (snapshotSchema < SCHEMA) return null
        // 文件不存在、内容损坏或旧统计口径不一致，都由核心存储层处理。
        return snapshotStorage.read()
    }

    fun writeSnapshot(snapshot: Snapshot) {
        snapshotStorage.write(snapshot)
        snapshotSchema = SCHEMA
        dataAt = System.currentTimeMillis()
        userName = snapshot.user.name
        userId = snapshot.user.id
        com.luolit.app.widget.ScheduleWidget.refresh(context)
    }

    fun clearData() {
        snapshotStorage.clear()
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
        // 电费走同一套统一身份认证，退出时一并清掉
        clearPower()
        // 查寝同走统一身份认证，退出时一并清掉
        clearCheckin()
        // 自动登录的密码属于账号数据：完全退出时两套凭证一并清掉，下次必须重新设置
        secrets.forgetAll()
        prefs.edit {
            remove(KEY_COOKIE)
            remove(KEY_NAME)
            remove(KEY_ID)
            remove(KEY_AT)
            remove(KEY_SCHEMA)
            remove(KEY_EXPIRED)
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

    /**
     * 「完全退出」专用：连 WebDAV 配置一起清掉（服务器、目录、账号、应用密码、
     * 自动同步开关与上次同步时间）。
     *
     * 普通的「退出登录」**不**调这个 —— 网盘是用户与网盘之间的约定，不是教务账号
     * 数据，退出教务后它应该还能继续用（手动上传 / 下载、兜底导入）。
     */
    fun clearDav() {
        prefs.edit {
            remove(KEY_DAV_SERVER)
            remove(KEY_DAV_DIR)
            remove(KEY_DAV_USER)
            remove(KEY_DAV_FILE)
            remove(KEY_DAV_PASS)
            remove(KEY_DAV_AUTO_UP)
            remove(KEY_DAV_AUTO_DOWN)
            remove(KEY_DAV_LAST)
        }
    }

    private companion object {
        /** 快照结构/派生统计口径的版本，改口径就 +1 让旧缓存失效。 */
        const val SCHEMA = 2
        const val POWER_DAILY_SCHEMA = 2
        const val KEY_COOKIE = "cookie"
        const val KEY_THEME_MODE = "themeMode"
        const val KEY_THEME_LIGHT = "themeLight"
        const val KEY_THEME_DARK = "themeDark"
        const val KEY_THEME_LEGACY = "theme"
        const val KEY_FONT = "fontScale"
        const val KEY_DOCK = "dockStyle"
        const val KEY_HAPTIC = "haptics"
        const val KEY_UI_STYLE = "uiStyle"
        const val KEY_DYNAMIC_COLOR = "dynamicColor"
        const val KEY_SEED_COLOR = "seedColor"
        const val KEY_AMOLED = "amoled"
        const val KEY_SCHEDULE_VIEW = "scheduleViewMode"
        const val KEY_HIDE_WEEKEND = "hideEmptyWeekend"
        const val KEY_SCHEDULE_DAYS = "scheduleDays"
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
        const val KEY_XSFW_COOKIE = "xsfwCookie"
        const val KEY_CHECKIN_REMINDER_ON = "checkinReminderOn"
        const val KEY_CHECKIN_REMINDER_LAST_DATE = "checkinReminderLastDate"
        const val KEY_CHECKIN_LAST_DATE = "checkinLastDate"
        const val KEY_CHECKIN_LAST_STATUS = "checkinLastStatus"
        const val KEY_CHECKIN_LAST_AT = "checkinLastAt"
        const val KEY_SSO_AUTO_LOGIN_ON = "ssoAutoLoginOn"
        const val KEY_SSO_AUTO_BLOCKED = "ssoAutoBlockedReason"
        const val KEY_SSO_AUTO_FAIL_AT = "ssoAutoLastFailAt"
        const val KEY_NAV_ORDER = "navOrder"
        const val KEY_NAV_HIDDEN = "navHidden"
        const val KEY_OVERVIEW_ORDER = "overviewOrder"
        const val KEY_OVERVIEW_HIDDEN = "overviewHidden"
        const val KEY_NAME = "userName"
        const val KEY_ID = "userId"
        const val KEY_NAME_MODE = "nameMode"
        const val KEY_NICKNAME = "nickname"
        const val KEY_AT = "dataAt"
        const val KEY_SCHEMA = "snapSchema"
        const val KEY_EXPIRED = "sessionExpired"
        const val KEY_CARD_COOKIE = "cardCookie"
        const val KEY_CARD_BALANCE = "cardBalance"
        const val KEY_CARD_EVER_BOUND = "cardEverBound"
        const val KEY_CARD_NAME = "cardName"
        const val KEY_CARD_NO = "cardNo"
        const val KEY_CARD_DEPT = "cardDept"
        const val KEY_CARD_VALID = "cardValid"
        const val KEY_CARD_WATER_OPENID = "cardWaterOpenId"
        const val KEY_CARD_AT = "cardAt"
        const val KEY_BATH_DEFAULT_CODE = "bathDefaultCode"
        const val KEY_BATH_LAST_CODE = "bathLastCode"
        const val KEY_BATH_ACTIVE_CODE = "bathActiveCode"
        const val KEY_BATH_ACTIVE_ROOM = "bathActiveRoom"
        const val KEY_BATH_ACTIVE_ROOM_CODE = "bathActiveRoomCode"
        const val KEY_BATH_ACTIVE_SLOT = "bathActiveSlot"
        const val KEY_BATH_ACTIVE_DATE = "bathActiveDate"
        const val KEY_BATH_ACTIVE_ORDER_NO = "bathActiveOrderNo"
        const val KEY_BATH_LAST_AT = "bathLastAt"
        const val KEY_CAS_FINGERPRINT = "casFingerprint"
        const val KEY_ZHYD_COOKIE = "zhydCookie"
        const val KEY_POWER_BUILDING = "powerBuilding"
        const val KEY_POWER_ROOM = "powerRoom"
        const val KEY_POWER_DEVICES = "powerDevices"
        const val KEY_POWER_KWH = "powerKwh"
        const val KEY_POWER_MONEY = "powerMoney"
        const val KEY_POWER_SUBSIDY = "powerSubsidy"
        const val KEY_POWER_SUBSIDY_MONEY = "powerSubsidyMoney"
        const val KEY_POWER_AT = "powerAt"
        const val KEY_POWER_DAILY_AT = "powerDailyAt"
        const val KEY_POWER_DAILY_ROOM = "powerDailyRoom"
        const val KEY_POWER_DAILY_SCHEMA = "powerDailySchema"
        const val KEY_PREF_AT = "prefAt"
        // WebDAV 同步。服务器地址与目录是**账号无关的设备配置**，退出登录不清；
        // 应用密码同理（它属于用户与网盘的约定，不是教务账号数据）。
        const val KEY_DAV_SERVER = "davServer"
        const val KEY_DAV_DIR = "davDirectory"
        const val KEY_DAV_USER = "davUser"
        const val KEY_DAV_FILE = "davFile"
        const val KEY_DAV_PASS = "davPassword" // 存的是 SyncSecret 的密文
        const val KEY_DAV_AUTO_UP = "davAutoUpload"
        const val KEY_DAV_AUTO_DOWN = "davAutoDownload"
        const val KEY_DAV_LAST = "davLastSyncAt"
    }
}
