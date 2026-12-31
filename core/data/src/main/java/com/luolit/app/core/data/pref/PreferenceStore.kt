package com.luolit.app.core.data.pref

import android.content.Context
import android.content.SharedPreferences
import java.io.IOException
import androidx.core.content.edit
import com.luolit.app.core.data.security.SyncSecret
import com.luolit.app.core.data.sync.SyncPrefs
import com.luolit.app.core.data.sync.RecordSync
import com.luolit.app.core.data.sync.SyncRecord
import com.luolit.app.core.data.sync.SyncRecords
import com.luolit.app.core.data.sync.WebDav
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

//所有读取都走 str / num 的「看磁盘实际类型」策略，不用 getString / getInt 直接强转，那是启动路径上的类崩溃源：刷机迁移、降级安装、手工导入偏好都可能把同一个 key 写成另一种类型，强转会抛 ClassCastException，用户连设置页都进不去。
class PreferenceStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun str(key: String, def: String = ""): String = prefs.all[key] as? String ?: def

    private fun num(key: String, def: Long): Long = (prefs.all[key] as? Number)?.toLong() ?: def

    fun readPrefRecords(): SyncRecords = synchronized(prefSyncLock) {
        val stored = RecordSync.decode(str(KEY_PREF_RECORDS)).orEmpty()
        val current = prefs.all
        val legacyAt = prefAt.coerceAtLeast(0)
        SyncablePrefs.mapNotNull { key ->
            val value = when (val raw = current[key]) {
                is String -> JsonPrimitive(raw)
                is Number -> JsonPrimitive(raw.toLong())
                else -> null
            }
            val old = stored[key]
            when {
                old != null && old.value == value -> key to old
                value != null -> key to SyncRecord(legacyAt, value)
                else -> null
            }
        }.toMap()
    }

    private fun writeSyncPref(key: String, value: JsonPrimitive) = synchronized(prefSyncLock) {
        val before = readPrefRecords()
        val after = RecordSync.update(before, RecordSync.values(before) + (key to value), System.currentTimeMillis())
        if (before != after) writePrefRecords(after, setOf(key))
    }

    fun mergePrefRecords(incoming: SyncRecords): Boolean = synchronized(prefSyncLock) {
        val valid = incoming.filter { (key, record) -> key in SyncablePrefs && validSyncValue(key, record) }
        val before = readPrefRecords()
        val after = RecordSync.merge(before, valid)
        val changed = after.keys.filter { before[it]?.value != after[it]?.value }.toSet()
        if (before != after) writePrefRecords(after, changed)
        changed.isNotEmpty()
    }

    private fun validSyncValue(key: String, record: SyncRecord): Boolean {
        if (record.value == null) return true
        val value = record.value as? JsonPrimitive ?: return false
        return when (key) {
            KEY_THEME_SEED -> !value.isString && value.longOrNull != null
            KEY_AUTO_EDU_MIN, KEY_AUTO_CARD_MIN -> !value.isString && value.intOrNull?.let { it in 15..1440 } == true
            KEY_DYNAMIC_COLOR, KEY_GLASS_EFFECT, KEY_AUTO_EDU_ON, KEY_AUTO_CARD_ON,
            KEY_CLASS_REMINDER_ON, KEY_POWER_LOW_ALERT_ON, KEY_CHECKIN_REMINDER_ON, KEY_KEEP_ALIVE_ON ->
                value.isString && value.content in setOf("on", "off")
            else -> value.isString
        }
    }

    private fun writePrefRecords(records: SyncRecords, keys: Set<String>) {
        val edit = prefs.edit()
        keys.forEach { key -> edit.putSyncValue(key, records[key]?.value as? JsonPrimitive) }
        edit.putString(KEY_PREF_RECORDS, RecordSync.encode(records))
        if (keys.isNotEmpty()) edit.putLong(KEY_PREF_AT, System.currentTimeMillis())
        if (!edit.commit()) throw IOException("无法保存设置同步记录")
    }

    private fun SharedPreferences.Editor.putSyncValue(key: String, value: JsonPrimitive?) {
        when {
            value == null -> remove(key)
            key == KEY_THEME_SEED -> putLong(key, requireNotNull(value.longOrNull))
            key == KEY_AUTO_EDU_MIN || key == KEY_AUTO_CARD_MIN -> putInt(key, requireNotNull(value.intOrNull))
            else -> putString(key, value.content)
        }
    }


    var themeMode: String
        get() = str(KEY_THEME_MODE)
        set(value) = writeSyncPref(KEY_THEME_MODE, JsonPrimitive(value))

    //小组件后台渲染路径里 uiMode 不可靠，跟随系统加系统深色会读到浅色，所以显式保存 resolvedDark。
    var resolvedDark: Boolean
        get() = resolvedDarkOrNull ?: false
        set(value) = prefs.edit { putString(KEY_RESOLVED_DARK, if (value) "dark" else "light") }

    val resolvedDarkOrNull: Boolean?
        get() = when (str(KEY_RESOLVED_DARK).trim().lowercase()) {
            "dark" -> true
            "light" -> false
            else -> null
        }

    //旧版唯一的 theme 字段，只用于一次性迁移。
    val legacyTheme: String?
        get() = prefs.all[KEY_THEME_LEGACY] as? String

    fun clearLegacyTheme() = prefs.edit(commit = true) { remove(KEY_THEME_LEGACY) }

    fun migrateLegacyTheme(value: String) = prefs.edit {
        putString(KEY_THEME_MODE, value)
        remove(KEY_THEME_LEGACY)
    }

    var dynamicColor: Boolean
        get() = str(KEY_DYNAMIC_COLOR, "on") != "off"
        set(value) = writeSyncPref(KEY_DYNAMIC_COLOR, JsonPrimitive(if (value) "on" else "off"))

    var themeSeed: Long
        get() = num(KEY_THEME_SEED, 0L)
        set(value) = writeSyncPref(KEY_THEME_SEED, JsonPrimitive(value))

    var glassEffect: Boolean
        get() = str(KEY_GLASS_EFFECT, "on") != "off"
        set(value) = writeSyncPref(KEY_GLASS_EFFECT, JsonPrimitive(if (value) "on" else "off"))

    var scheduleViewMode: String
        get() = str(KEY_SCHEDULE_VIEW_MODE, "week")
        set(value) = prefs.edit { putString(KEY_SCHEDULE_VIEW_MODE, value) }


    var overviewOrder: String
        get() = str(KEY_OVERVIEW_ORDER)
        set(value) = writeSyncPref(KEY_OVERVIEW_ORDER, JsonPrimitive(value))

    var overviewHidden: String
        get() = str(KEY_OVERVIEW_HIDDEN)
        set(value) = writeSyncPref(KEY_OVERVIEW_HIDDEN, JsonPrimitive(value))

    //用 commit = true 而非三次独立异步 apply()：用户改完卡片顺序立刻划掉进程时，异步写盘可能还没刷完，重进就会退回旧顺序。
    fun saveOverviewLayout(order: String, hidden: String, at: Long) {
        prefs.edit(commit = true) {
            putString(KEY_OVERVIEW_ORDER, order)
            putString(KEY_OVERVIEW_HIDDEN, hidden)
            putLong(KEY_PREF_AT, at)
        }
    }


    //概览与课表不可关，解析时会强制放出来（见 PageLayout.parse）。
    var navHidden: String
        get() = str(KEY_NAV_HIDDEN)
        set(value) = writeSyncPref(KEY_NAV_HIDDEN, JsonPrimitive(value))

    var nameMode: String
        get() = str(KEY_NAME_MODE, "real")
        set(value) = writeSyncPref(KEY_NAME_MODE, JsonPrimitive(value))

    var nickname: String
        get() = str(KEY_NICKNAME)
        set(value) = writeSyncPref(KEY_NICKNAME, JsonPrimitive(value))

    var launcherIcon: String
        get() = str(KEY_LAUNCHER_ICON, "Default")
        set(value) = prefs.edit { putString(KEY_LAUNCHER_ICON, value) }

    var autoUpdateCheck: Boolean
        get() = str(KEY_AUTO_UPDATE_CHECK, "on") == "on"
        set(value) = prefs.edit { putString(KEY_AUTO_UPDATE_CHECK, if (value) "on" else "off") }

    var updateLastCheckDate: String
        get() = str(KEY_UPDATE_LAST_CHECK_DATE)
        set(value) = prefs.edit { putString(KEY_UPDATE_LAST_CHECK_DATE, value) }

    var updateLastCheckAt: Long
        get() = num(KEY_UPDATE_LAST_CHECK_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_UPDATE_LAST_CHECK_AT, value) }

    var updateLastFailAt: Long
        get() = num(KEY_UPDATE_LAST_FAIL_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_UPDATE_LAST_FAIL_AT, value) }

    //上次已经通知过的版本号，避免同一个版本每天弹一次。
    var updateNotifiedVersion: String
        get() = str(KEY_UPDATE_NOTIFIED_VERSION)
        set(value) = prefs.edit { putString(KEY_UPDATE_NOTIFIED_VERSION, value) }

    //为什么不能共用一个：改主题只该影响设置那一路。
    var davExamsHash: String
        get() = str(KEY_DAV_EXAMS_HASH)
        set(value) = prefs.edit { putString(KEY_DAV_EXAMS_HASH, value) }

    var davPrefsHash: String
        get() = str(KEY_DAV_PREFS_HASH)
        set(value) = prefs.edit { putString(KEY_DAV_PREFS_HASH, value) }

    var davTimetableHash: String
        get() = str(KEY_DAV_TIMETABLE_HASH)
        set(value) = prefs.edit { putString(KEY_DAV_TIMETABLE_HASH, value) }

    //两个作用，缺一不可
    //上传方点「上传本机」后立刻把编号记成自己的，否则它下次同步会看到自己写的标记，执行一遍、再清掉，另一台设备永远看不到这条指令
    var davExamsCoverDone: String
        get() = str(KEY_DAV_EXAMS_COVER)
        set(value) = prefs.edit { putString(KEY_DAV_EXAMS_COVER, value) }

    var davPrefsCoverDone: String
        get() = str(KEY_DAV_PREFS_COVER)
        set(value) = prefs.edit { putString(KEY_DAV_PREFS_COVER, value) }

    var davTimetableCoverDone: String
        get() = str(KEY_DAV_TIMETABLE_COVER)
        set(value) = prefs.edit { putString(KEY_DAV_TIMETABLE_COVER, value) }

    fun davCoverDone(channelKey: String): String = when (channelKey) {
        "exams" -> davExamsCoverDone
        "prefs" -> davPrefsCoverDone
        "timetable" -> davTimetableCoverDone
        else -> ""
    }

    fun setDavCoverDone(channelKey: String, coverId: String) {
        when (channelKey) {
            "exams" -> davExamsCoverDone = coverId
            "prefs" -> davPrefsCoverDone = coverId
            "timetable" -> davTimetableCoverDone = coverId
        }
    }

    fun davBaseline(channelKey: String): String = when (channelKey) {
        "exams" -> davExamsHash
        "prefs" -> davPrefsHash
        "timetable" -> davTimetableHash
        else -> ""
    }

    fun setDavBaseline(channelKey: String, hash: String) {
        when (channelKey) {
            "exams" -> davExamsHash = hash
            "prefs" -> davPrefsHash = hash
            "timetable" -> davTimetableHash = hash
        }
    }


    var autoEduRefreshOn: Boolean
        get() = str(KEY_AUTO_EDU_ON) == "on"
        set(value) = writeSyncPref(KEY_AUTO_EDU_ON, JsonPrimitive(if (value) "on" else "off"))

    var autoEduRefreshMinutes: Int
        get() = num(KEY_AUTO_EDU_MIN, 60L).toInt().coerceIn(15, 1440)
        set(value) = writeSyncPref(KEY_AUTO_EDU_MIN, JsonPrimitive(value.coerceIn(15, 1440)))

    var autoEduRefreshAt: Long
        get() = num(KEY_AUTO_EDU_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_AUTO_EDU_AT, value) }

    var autoCardRefreshOn: Boolean
        get() = str(KEY_AUTO_CARD_ON) == "on"
        set(value) = writeSyncPref(KEY_AUTO_CARD_ON, JsonPrimitive(if (value) "on" else "off"))

    var autoCardRefreshMinutes: Int
        get() = num(KEY_AUTO_CARD_MIN, 60L).toInt().coerceIn(15, 1440)
        set(value) = writeSyncPref(KEY_AUTO_CARD_MIN, JsonPrimitive(value.coerceIn(15, 1440)))

    var autoCardRefreshAt: Long
        get() = num(KEY_AUTO_CARD_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_AUTO_CARD_AT, value) }

    var classReminderOn: Boolean
        get() = str(KEY_CLASS_REMINDER_ON) == "on"
        set(value) = writeSyncPref(KEY_CLASS_REMINDER_ON, JsonPrimitive(if (value) "on" else "off"))

    //已提醒过的那节课，避免同节课重复通知。
    var lastClassReminderKey: String
        get() = str(KEY_CLASS_REMINDER_LAST_KEY)
        set(value) = prefs.edit { putString(KEY_CLASS_REMINDER_LAST_KEY, value) }

    var powerLowAlertOn: Boolean
        get() = str(KEY_POWER_LOW_ALERT_ON) == "on"
        set(value) = writeSyncPref(KEY_POWER_LOW_ALERT_ON, JsonPrimitive(if (value) "on" else "off"))

    var powerLowAlertAt: Long
        get() = num(KEY_POWER_LOW_ALERT_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_POWER_LOW_ALERT_AT, value) }

    //退出登录时 resetSessionScoped 会显式写 off，避免没有凭证还继续排探针。
    var keepAliveOn: Boolean
        get() = str(KEY_KEEP_ALIVE_ON, "on") == "on"
        set(value) = writeSyncPref(KEY_KEEP_ALIVE_ON, JsonPrimitive(if (value) "on" else "off"))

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
        set(value) = writeSyncPref(KEY_CHECKIN_REMINDER_ON, JsonPrimitive(if (value) "on" else "off"))

    var checkinReminderLastDate: String
        get() = str(KEY_CHECKIN_REMINDER_LAST_DATE)
        set(value) = prefs.edit { putString(KEY_CHECKIN_REMINDER_LAST_DATE, value) }

    var checkinReminderNextAt: Long
        get() = num(KEY_CHECKIN_REMINDER_NEXT_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_CHECKIN_REMINDER_NEXT_AT, value) }

    var bathAutoCancelOn: Boolean
        get() = str(KEY_BATH_AUTO_CANCEL_ON, "off") == "on"
        set(value) = prefs.edit { putString(KEY_BATH_AUTO_CANCEL_ON, if (value) "on" else "off") }

    var bathAutoCancelMode: String
        get() = str(KEY_BATH_AUTO_CANCEL_MODE, "countdown")
        set(value) = prefs.edit { putString(KEY_BATH_AUTO_CANCEL_MODE, value) }

    var bathAutoCancelMinutes: Int
        get() = num(KEY_BATH_AUTO_CANCEL_MIN, 45L).toInt()
        set(value) = prefs.edit { putInt(KEY_BATH_AUTO_CANCEL_MIN, value) }

    var bathAutoCancelShowerMinutes: Int
        get() = num(KEY_BATH_AUTO_CANCEL_SHOWER_MIN, 15L).toInt()
        set(value) = prefs.edit { putInt(KEY_BATH_AUTO_CANCEL_SHOWER_MIN, value) }

    var bathAutoCancelGuideSeen: Boolean
        get() = str(KEY_BATH_AUTO_CANCEL_GUIDE_SEEN, "off") == "on"
        set(value) = prefs.edit(commit = true) {
            putString(KEY_BATH_AUTO_CANCEL_GUIDE_SEEN, if (value) "on" else "off")
        }

    var ssoAutoBlockedReason: String
        get() = str(KEY_SSO_AUTO_BLOCKED)
        set(value) = prefs.edit { putString(KEY_SSO_AUTO_BLOCKED, value) }

    var ssoAutoLastFailAt: Long
        get() = num(KEY_SSO_AUTO_FAIL_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_SSO_AUTO_FAIL_AT, value) }

    var eduAutoBlockedReason: String
        get() = str("eduAutoBlockedReason")
        set(value) = prefs.edit(commit = true) { putString("eduAutoBlockedReason", value) }

    var eduAutoLastFailAt: Long
        get() = num("eduAutoLastFailAt", 0L)
        set(value) = prefs.edit(commit = true) { putLong("eduAutoLastFailAt", value) }

    var eduAutoLastOkAt: Long
        get() = num("eduAutoLastOkAt", 0L)
        set(value) = prefs.edit(commit = true) { putLong("eduAutoLastOkAt", value) }

    var eduAutoFailureCount: Int
        get() = num("eduAutoFailureCount", 0L).toInt()
        set(value) = prefs.edit(commit = true) { putLong("eduAutoFailureCount", value.toLong()) }

    var ssoAutoLastOkAt: Long
        get() = num(KEY_SSO_AUTO_OK_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_SSO_AUTO_OK_AT, value) }

    var ssoAutoLoginDay: String
        get() = str(KEY_SSO_AUTO_DAY)
        set(value) = prefs.edit { putString(KEY_SSO_AUTO_DAY, value) }

    var ssoAutoLoginCount: Int
        get() = num(KEY_SSO_AUTO_COUNT, 0L).toInt()
        set(value) = prefs.edit { putLong(KEY_SSO_AUTO_COUNT, value.toLong()) }

    var ssoAutoTotalAttempts: Int
        get() = num(KEY_SSO_AUTO_TOTAL, 0L).toInt()
        set(value) = prefs.edit { putLong(KEY_SSO_AUTO_TOTAL, value.toLong()) }

    var ssoAutoSuccessCount: Int
        get() = num(KEY_SSO_AUTO_SUCCESS, 0L).toInt()
        set(value) = prefs.edit { putLong(KEY_SSO_AUTO_SUCCESS, value.toLong()) }

    var ssoAutoFailCount: Int
        get() = num(KEY_SSO_AUTO_FAIL, 0L).toInt()
        set(value) = prefs.edit { putLong(KEY_SSO_AUTO_FAIL, value.toLong()) }


    var davServer: String
        get() = str(KEY_DAV_SERVER, WebDav.JIANGUOYUN_URL)
        set(value) = prefs.edit { putString(KEY_DAV_SERVER, value) }

    var davDirectory: String
        get() = str(KEY_DAV_DIR, "/luolit")
        set(value) = prefs.edit { putString(KEY_DAV_DIR, value) }

    var davUser: String
        get() = str(KEY_DAV_USER)
        set(value) = prefs.edit { putString(KEY_DAV_USER, value) }

    var davPassword: String
        get() = SyncSecret.decrypt(str(KEY_DAV_PASS))
        set(value) = prefs.edit { putString(KEY_DAV_PASS, SyncSecret.encrypt(value)) }

    //有没有存过应用密码（不解密就能判断，避免为了显示开关去动 Keystore）。
    val davHasPassword: Boolean get() = str(KEY_DAV_PASS).isNotEmpty()

    var davAutoUpload: Boolean
        get() = str(KEY_DAV_AUTO_UP, "on") == "on"
        set(value) = prefs.edit { putString(KEY_DAV_AUTO_UP, if (value) "on" else "off") }

    var davLastSyncAt: Long
        get() = num(KEY_DAV_LAST, 0L)
        set(value) = prefs.edit { putLong(KEY_DAV_LAST, value) }

    var prefAt: Long
        get() = num(KEY_PREF_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_PREF_AT, value) }

    var onboardingState: String
        get() = str(KEY_ONBOARDING_STATE)
        set(value) = prefs.edit(commit = true) { putString(KEY_ONBOARDING_STATE, value) }

    var onboardingStep: Int
        get() = num(KEY_ONBOARDING_STEP, 0L).toInt().coerceIn(0, 3)
        set(value) = prefs.edit(commit = true) { putInt(KEY_ONBOARDING_STEP, value.coerceIn(0, 3)) }

    var onboardingCloudSkipped: Boolean
        get() = str(KEY_ONBOARDING_CLOUD_SKIPPED) == "on"
        set(value) = prefs.edit(commit = true) {
            putString(KEY_ONBOARDING_CLOUD_SKIPPED, if (value) "on" else "off")
        }

    fun saveOnboardingProgress(state: String, step: Int, cloudSkipped: Boolean) {
        prefs.edit(commit = true) {
            putString(KEY_ONBOARDING_STATE, state)
            putInt(KEY_ONBOARDING_STEP, step.coerceIn(0, 3))
            putString(KEY_ONBOARDING_CLOUD_SKIPPED, if (cloudSkipped) "on" else "off")
        }
    }

    fun exportPrefs(): SyncPrefs = SyncPrefs(
        themeMode = themeMode,
        overviewOrder = overviewOrder,
        overviewHidden = overviewHidden,
        hasOverviewHidden = prefs.contains(KEY_OVERVIEW_HIDDEN),
        navHidden = navHidden,
        hasNavHidden = prefs.contains(KEY_NAV_HIDDEN),
        nameMode = nameMode,
        nickname = nickname,
        hasNickname = prefs.contains(KEY_NICKNAME),
        dynamicColor = str(KEY_DYNAMIC_COLOR),
        themeSeed = themeSeed,
        glassEffect = str(KEY_GLASS_EFFECT),
        classReminderOn = str(KEY_CLASS_REMINDER_ON),
        powerLowAlertOn = str(KEY_POWER_LOW_ALERT_ON),
        checkinReminderOn = str(KEY_CHECKIN_REMINDER_ON),
        keepAliveOn = str(KEY_KEEP_ALIVE_ON),
        autoEduRefreshOn = str(KEY_AUTO_EDU_ON),
        autoEduRefreshMinutes = if (prefs.contains(KEY_AUTO_EDU_MIN)) autoEduRefreshMinutes else 0,
        autoCardRefreshOn = str(KEY_AUTO_CARD_ON),
        autoCardRefreshMinutes = if (prefs.contains(KEY_AUTO_CARD_MIN)) autoCardRefreshMinutes else 0,
    )

    fun importPrefs(incoming: SyncPrefs) {
        if (incoming.isEmpty) return
        fun validToggle(value: String): String? = when (value.trim().lowercase()) {
            "on" -> "on"
            "off" -> "off"
            else -> null
        }
        prefs.edit(commit = true) {
            if (incoming.themeMode.isNotBlank()) putString(KEY_THEME_MODE, incoming.themeMode)
            if (incoming.overviewOrder.isNotBlank()) putString(KEY_OVERVIEW_ORDER, incoming.overviewOrder)
            if (incoming.hasOverviewHidden || incoming.overviewHidden.isNotBlank()) {
                putString(KEY_OVERVIEW_HIDDEN, incoming.overviewHidden)
            }
            if (incoming.hasNavHidden || incoming.navHidden.isNotBlank()) {
                putString(KEY_NAV_HIDDEN, incoming.navHidden)
            }
            if (incoming.nameMode.isNotBlank()) putString(KEY_NAME_MODE, incoming.nameMode)
            if (incoming.hasNickname || incoming.nickname.isNotBlank()) {
                putString(KEY_NICKNAME, incoming.nickname)
            }
            validToggle(incoming.dynamicColor)?.let { putString(KEY_DYNAMIC_COLOR, it) }
            if (incoming.themeSeed != 0L) putLong(KEY_THEME_SEED, incoming.themeSeed)
            validToggle(incoming.glassEffect)?.let { putString(KEY_GLASS_EFFECT, it) }
            validToggle(incoming.classReminderOn)?.let { putString(KEY_CLASS_REMINDER_ON, it) }
            validToggle(incoming.powerLowAlertOn)?.let { putString(KEY_POWER_LOW_ALERT_ON, it) }
            validToggle(incoming.checkinReminderOn)?.let { putString(KEY_CHECKIN_REMINDER_ON, it) }
            validToggle(incoming.keepAliveOn)?.let { putString(KEY_KEEP_ALIVE_ON, it) }
            validToggle(incoming.autoEduRefreshOn)?.let { putString(KEY_AUTO_EDU_ON, it) }
            if (incoming.autoEduRefreshMinutes in 15..1440) {
                putInt(KEY_AUTO_EDU_MIN, incoming.autoEduRefreshMinutes)
            }
            validToggle(incoming.autoCardRefreshOn)?.let { putString(KEY_AUTO_CARD_ON, it) }
            if (incoming.autoCardRefreshMinutes in 15..1440) {
                putInt(KEY_AUTO_CARD_MIN, incoming.autoCardRefreshMinutes)
            }
            putLong(KEY_PREF_AT, System.currentTimeMillis())
        }
    }

    fun resetSessionScoped() {
        prefs.edit(commit = true) {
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
            remove(KEY_CLASS_REMINDER_ON)
            remove(KEY_POWER_LOW_ALERT_ON)
            //保活默认开，退出登录必须显式写 off；否则删键后会按默认值重新变成开启
            putString(KEY_KEEP_ALIVE_ON, "off")
            remove(KEY_CHECKIN_REMINDER_ON)
            remove(KEY_CHECKIN_REMINDER_NEXT_AT)
            remove(KEY_BATH_AUTO_CANCEL_ON)
            remove(KEY_BATH_AUTO_CANCEL_MODE)
            remove(KEY_BATH_AUTO_CANCEL_MIN)
            remove(KEY_BATH_AUTO_CANCEL_SHOWER_MIN)
            remove("eduAutoLoginOn")
            remove("ssoAutoLoginOn")
            remove(KEY_SSO_AUTO_BLOCKED)
            remove(KEY_SSO_AUTO_FAIL_AT)
            remove(KEY_SSO_AUTO_OK_AT)
            remove(KEY_SSO_AUTO_DAY)
            remove(KEY_SSO_AUTO_COUNT)
            remove("eduAutoBlockedReason")
            remove("eduAutoLastFailAt")
            remove("eduAutoLastOkAt")
            remove("eduAutoFailureCount")
        }
    }

    fun clearDav() {
        prefs.edit(commit = true) {
            remove(KEY_DAV_USER)
            remove(KEY_DAV_PASS)
            remove(KEY_DAV_AUTO_UP)
            remove(KEY_DAV_LAST)
            //基线一起清：换了账号后旧账号的哈希毫无意义，留着会让第一次同步误判成「云端没变」
            remove(KEY_DAV_EXAMS_HASH)
            remove(KEY_DAV_PREFS_HASH)
            remove(KEY_DAV_TIMETABLE_HASH)
            remove(KEY_DAV_EXAMS_COVER)
            remove(KEY_DAV_PREFS_COVER)
            remove(KEY_DAV_TIMETABLE_COVER)
        }
    }

    private companion object {
        val prefSyncLock = Any()
        const val KEY_PREF_RECORDS = "webdavPrefRecordsV2"
        val SyncablePrefs = setOf(
            KEY_THEME_MODE, KEY_OVERVIEW_ORDER, KEY_OVERVIEW_HIDDEN, KEY_NAV_HIDDEN, KEY_NAME_MODE, KEY_NICKNAME,
            KEY_DYNAMIC_COLOR, KEY_THEME_SEED, KEY_GLASS_EFFECT,
            KEY_CLASS_REMINDER_ON, KEY_POWER_LOW_ALERT_ON, KEY_CHECKIN_REMINDER_ON, KEY_KEEP_ALIVE_ON,
            KEY_AUTO_EDU_ON, KEY_AUTO_EDU_MIN, KEY_AUTO_CARD_ON, KEY_AUTO_CARD_MIN,
        )
        const val FILE = "litkb"
        const val KEY_THEME_MODE = "themeMode"
        const val KEY_RESOLVED_DARK = "resolvedDark"
        const val KEY_THEME_LEGACY = "theme"
        const val KEY_DYNAMIC_COLOR = "dynamicColor"
        const val KEY_THEME_SEED = "themeSeed"
        const val KEY_GLASS_EFFECT = "glassEffect"
        const val KEY_SCHEDULE_VIEW_MODE = "scheduleViewMode"
        const val KEY_OVERVIEW_ORDER = "overviewOrder"
        const val KEY_OVERVIEW_HIDDEN = "overviewHidden"
        const val KEY_NAV_HIDDEN = "navHidden"
        const val KEY_NAME_MODE = "nameMode"
        const val KEY_NICKNAME = "nickname"
        const val KEY_LAUNCHER_ICON = "launcherIcon"
        const val KEY_AUTO_UPDATE_CHECK = "autoUpdateCheck"
        const val KEY_UPDATE_LAST_CHECK_DATE = "updateLastCheckDate"
        const val KEY_UPDATE_LAST_CHECK_AT = "updateLastCheckAt"
        const val KEY_UPDATE_LAST_FAIL_AT = "updateLastFailAt"
        const val KEY_UPDATE_NOTIFIED_VERSION = "updateNotifiedVersion"
        const val KEY_DAV_EXAMS_HASH = "davExamsHash"
        const val KEY_DAV_PREFS_HASH = "davPrefsHash"
        const val KEY_DAV_TIMETABLE_HASH = "davTimetableHash"
        const val KEY_DAV_EXAMS_COVER = "davExamsCover"
        const val KEY_DAV_PREFS_COVER = "davPrefsCover"
        const val KEY_DAV_TIMETABLE_COVER = "davTimetableCover"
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
        const val KEY_CHECKIN_REMINDER_NEXT_AT = "checkinReminderNextAt"
        const val KEY_BATH_AUTO_CANCEL_ON = "bathAutoCancelOn"
        const val KEY_BATH_AUTO_CANCEL_MODE = "bathAutoCancelMode"
        const val KEY_BATH_AUTO_CANCEL_MIN = "bathAutoCancelMinutes"
        const val KEY_BATH_AUTO_CANCEL_SHOWER_MIN = "bathAutoCancelShowerMinutes"
        const val KEY_BATH_AUTO_CANCEL_GUIDE_SEEN = "bathAutoCancelGuideSeen"
        const val KEY_SSO_AUTO_BLOCKED = "ssoAutoBlockedReason"
        const val KEY_SSO_AUTO_FAIL_AT = "ssoAutoLastFailAt"
        const val KEY_SSO_AUTO_OK_AT = "ssoAutoLastOkAt"
        const val KEY_SSO_AUTO_DAY = "ssoAutoLoginDay"
        const val KEY_SSO_AUTO_COUNT = "ssoAutoLoginCount"
        const val KEY_SSO_AUTO_TOTAL = "ssoAutoTotalAttempts"
        const val KEY_SSO_AUTO_SUCCESS = "ssoAutoSuccessCount"
        const val KEY_SSO_AUTO_FAIL = "ssoAutoFailCount"
        const val KEY_DAV_SERVER = "davServer"
        const val KEY_DAV_DIR = "davDirectory"
        const val KEY_DAV_USER = "davUser"
        const val KEY_DAV_PASS = "davPassword"
        const val KEY_DAV_AUTO_UP = "davAutoUpload"
        const val KEY_DAV_LAST = "davLastSyncAt"
        const val KEY_PREF_AT = "prefAt"
        const val KEY_ONBOARDING_STATE = "onboardingState"
        const val KEY_ONBOARDING_STEP = "onboardingStep"
        const val KEY_ONBOARDING_CLOUD_SKIPPED = "onboardingCloudSkipped"
    }
}
