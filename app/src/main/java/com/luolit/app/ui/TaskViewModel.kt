package com.luolit.app.ui

import com.luolit.app.model.FontScale
import com.luolit.app.model.SeedPreset
import com.luolit.app.model.UiStyle

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.card.CardService
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.CasSso
import com.luolit.app.core.data.jw.DataService
import com.luolit.app.core.model.Exam
import com.luolit.app.core.data.sync.ImportPlan
import com.luolit.app.core.data.jw.ManualExam
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.core.model.Snapshot
import com.luolit.app.data.Store
import com.luolit.app.core.data.sync.SyncBundle
import com.luolit.app.core.data.sync.SyncCard
import com.luolit.app.core.data.support.UpdateChecker
import com.luolit.app.core.data.support.UpdateInfo
import com.luolit.app.core.data.sync.WebDav
import com.luolit.app.core.data.campus.ZhydService
import com.luolit.app.core.data.support.compareVersions
import com.luolit.app.login.WebSession
import com.luolit.app.notify.AppNotifier
import com.luolit.app.notify.BackgroundHealth
import com.luolit.app.notify.CheckinReminderScheduler
import com.luolit.app.notify.ClassReminderScheduler
import com.luolit.app.notify.KeepAliveProbeJob
import com.luolit.app.notify.KeepAliveScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import com.luolit.app.core.model.Week
import com.luolit.app.core.model.Grades

enum class Phase {
    Boot,
    NeedLogin,
    /** 未登录、本机也没数据：从网盘恢复数据的配置页。 */
    DavSetup,
    Loading,
    Ready,
    Failed,
}

/** 刷新指示器的瞬时反馈：空闲 / 成功 / 需要说明的失败或提示。 */
enum class RefreshMark {
    None,

    /** 刷新成功。 */
    Ok,

    /**
     * 一句**中性**说明，不是故障：典型场景是「没有任何登录态」。
     *
     * 与 [Warn] 分开的理由很直接：主动退出登录之后下拉刷新，用户没做错任何事，
     * 弹一个黄三角等于告诉他「出问题了」。这里只把事实摊开（未登录），
     * 不报警、不兜底、不拿云端旧数据覆盖本地。
     */
    Notice,

    /** 需要提醒的故障：登录态被服务端判失效、或网络失败。 */
    Warn,
}

/**
 * 概览页首行「称呼」的来源。
 *
 * [Real] 用教务里的真实姓名；[Nick] 用用户自己在设置里写的昵称。
 * 两者都缺时统一回落成「同学」——宁可叫一声同学，也不摆一个空白或半截学号。
 */
enum class NameMode(val label: String) {
    Real("真实姓名"),
    Nick("昵称"),
    ;

    companion object {
        fun of(name: String?): NameMode =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: Real
    }
}

/**
 * 外观的三种选择。
 *
 * [System] 跟着系统的深色开关走：系统变了只改当前显示的深浅，不改用户选过的模式。
 * 旧版本只存 Light / Dark，读到 System 之外的值一律回落 Light。
 */
enum class ThemeMode(val label: String) {
    Light("浅色"),
    Dark("深色"),
    System("跟随系统"),
    ;

    companion object {
        fun of(name: String?): ThemeMode = when (name?.trim()?.lowercase()) {
            "dark" -> Dark
            "system" -> System
            "light" -> Light
            else -> entries.firstOrNull { it.name.equals(name?.trim(), ignoreCase = true) } ?: Light
        }
    }
}

/**
 * 定时刷新的一组设置：开关、间隔（分钟）、上次触发时间。
 *
 * [at] 不叫 lastAt：它记的是**上一次真正到点并触发刷新**的时刻，不是数据更新时间。
 * 进程被杀期间不会刷新，重新启动时拿系统时间和它比一次，补上错过的那次。
 */
data class AutoRefreshUi(
    val enabled: Boolean = false,
    val minutes: Int = 60,
    val at: Long = 0L,
) {
    /** 距上次触发是否已经超过一个间隔。 */
    fun due(now: Long = System.currentTimeMillis()): Boolean =
        enabled && at > 0L && now - at >= minutes * 60_000L
}

data class UiState(
    val phase: Phase = Phase.Boot,
    val snapshot: Snapshot? = null,
    val error: String? = null,
    val refreshing: Boolean = false,
    /**
     * 深色还是亮色。只有两种，默认亮。
     *
     * 不再是一整个 ThemeSpec：拟态的底色和影子是绑定的一组数值，
     * 换配色就得重算影子，所以"多主题"没有留下接口。
     */
    val dark: Boolean = false,
    /** 外观模式：浅色 / 深色 / 跟随系统。 */
    val themeMode: ThemeMode = ThemeMode.Light,
    val fontScale: FontScale = FontScale.Large,
    /** 竖屏 dock 的外观：经典通栏 / 悬浮胶囊。 */
    val dockStyle: DockStyle = DockStyle.Classic,
    /** 界面风格：Material 3 Expressive（默认） / 经典拟态 Neo。 */
    val uiStyle: UiStyle = UiStyle.M3E,
    /** 是否跟随 Android 12+ 壁纸动态取色（Material You）。 */
    val dynamicColor: Boolean = true,
    /** 种子色板 ID。 */
    val seedColor: String = SeedPreset.GoogleBlue.id,
    /** 纯黑 AMOLED 深色模式。 */
    val amoled: Boolean = false,
    /** 竖屏课表默认视图：week / day。 */
    val scheduleViewMode: String = "week",
    /** 整周网格无课周末自动收起。 */
    val hideEmptyWeekend: Boolean = false,
    /** 课表每周显示天数：5（周一至周五）或 7（含周末）。 */
    val scheduleDays: Int = 5,
    /** 外部拉起指定页面（例如小组件点击跳转到 "schedule"）。 */
    val routeHint: String? = null,
    /** 触感反馈开关，默认开。关掉后所有点击、长按都不震。 */
    val haptics: Boolean = true,
    /** 教务数据的定时刷新（只影响课表/考试/成绩）。 */
    val eduRefresh: AutoRefreshUi = AutoRefreshUi(),
    /** 统一身份账户（校园卡）的定时刷新。 */
    val cardRefresh: AutoRefreshUi = AutoRefreshUi(),
    /** 概览首行的称呼方式：真实姓名 or 昵称。 */
    val nameMode: NameMode = NameMode.Real,
    /** 昵称；空串时概览回落成「同学」。 */
    val nickname: String = "",
    /**
     * 导航的排布（顺序 + 显隐）。
     *
     * 放进 [UiState] 而不是自己单开一条流：它变化时 dock、侧栏、分页三处要同时换，
     * 一处读新值、另一处读旧值就会错位（点了「考试」翻到别页）。放在同一个状态对象里，
     * 一次重组全线一致。
     */
    val nav: NavLayout = NavLayout.Default,
    /**
     * 概览页卡片的排布（顺序 + 显隐）。
     *
     * 单独一份、不并进 [nav]：两者语义不同，一个是「有哪些页」，一个是「首页先看什么」；
     * 合在一起会让「恢复默认」一次改掉两处，用户想只重置卡片时无从下手。
     */
    val overview: OverviewLayout = OverviewLayout.Default,
    val toast: String? = null,
    val weekIndex: Int = 0,
    /** 「考试」页当前选中的学期代码，空串 = 全部学期。 */
    val examTerm: String = "",
    /** 「成绩」页当前选中的学期键，空串 = 全部学期（默认）。 */
    val gradeTerm: String = "",
    val gradeQuery: String = "",
    val lastSyncAt: Long = 0L,
    /**
     * 手动添加的期末考试（专业课）。
     *
     * 教务只发布公共课考试，这份列表是补足它的；显示时与 [snapshot] 里的考次合并。
     * 单独存、单独增删，刷新课表不会把它带走。
     */
    val manualExams: List<Exam> = emptyList(),
    /** 下拉刷新胶囊上的成功/提示/失败标记。 */
    val refreshMark: RefreshMark = RefreshMark.None,
    /** Warn 时显示给用户的原因（展开 3s、收起后黄三角再留 5s）。 */
    val refreshReason: String? = null,
    /** 检查更新的状态。 */
    val updateState: UpdateState = UpdateState.Idle,
    /**
     * 登录态已失效，但本地还有缓存：**照常显示数据，只是不能改、不能刷新**。
     *
     * 只有「确实有东西可看」时才进这个状态；一份缓存都没有时仍然只能去登录。
     */
    val readOnly: Boolean = false,
    /**
     * 只读的原因是不是「登录态被教务判失效」。
     *
     * [readOnly] 只说明「现在没有可用登录态」，但这句话有两种来源：一是教务返回未登录
     * （该说「登录态已失效」），二是用户自己点了「退出登录」（该说「未登录 · 正在浏览缓存」）。
     * 两者都进只读，但文案不能一样 —— 主动退出的人看到「已失效」会以为出了故障。
     */
    val everExpired: Boolean = false,
    /**
     * 「该登录了」的计数器。
     *
     * 只读态下点了刷新、加了考试这类需要账号的操作，就把它 +1；外壳监听这个值拉起
     * 登录页。用一个只增不减的计数而不是布尔值，是因为「连续两次点刷新」也要能触发
     * 两次——布尔值第二次不会变化，界面收不到事件。
     */
    val loginRequest: Long = 0L,
    /**
     * 校园卡余额（一校通）。
     *
     * 和教务是两套登录态：这里失效不会影响课表，课表失效也不影响余额 ——
     * 所以它是独立的一块状态，不复用 [readOnly]。
     */
    val card: CardUi = CardUi(),
    /**
     * 寝室电费（智慧用电）。
     *
     * 和校园卡同源（都靠统一身份认证的 CAS 会话），但单独一块状态：
     * 电费会话过期只影响这张卡，不该把校园卡账号也判成失效。
     */
    val power: PowerUi = PowerUi(),
    /**
     * 教务自动登录的配置状态。
     *
     * 和 [card] 的自动登录完全独立：教务走自己的 `/new/login`（图片验证码），
     * 统一身份认证走 CAS（滑块 + 可选企业微信动态码），两套凭证分开存、分开开关。
     */
    val eduAuto: EduAutoUi = EduAutoUi(),
    /** 统一身份认证（CAS）本地记住密码状态：只自动填写、不自动提交，绝不上传。 */
    val ssoAuto: EduAutoUi = EduAutoUi(),
    /** 提醒与统一身份后台保活探针状态。 */
    val notify: NotifyUi = NotifyUi(),
    /** 智能查寝状态。 */
    val checkin: CheckinUi = CheckinUi(),
    /** 澡堂用水码状态。 */
    val bath: BathUi = BathUi(),
    /**
     * WebDAV 同步（默认坚果云）。
     *
     * 和 [card] 一样是独立的一块：同步失败不影响教务数据，教务失效也不影响同步。
     */
    val dav: DavUi = DavUi(),
)

/**
 * WebDAV 同步的界面状态。
 *
 * [server] / [directory] / [user] 是**明文回显**（设置页要能编辑）；密码只以
 * [hasPassword] 的形式出现，界面上永远不回显明文，改了才覆盖。
 */
data class DavUi(
    val server: String = WebDav.JIANGUOYUN_URL,
    val directory: String = "/luolit",
    val user: String = "",
    val file: String = WebDav.DEFAULT_REMOTE_FILE,
    val hasPassword: Boolean = false,
    val autoUpload: Boolean = true,
    val autoDownload: Boolean = true,
    /** 上一次成功同步的时刻（上传或下载都算）。 */
    val lastAt: Long = 0L,
    val busy: Boolean = false,
    /** 正在做什么，按钮上文案用。 */
    val busyLabel: String = "",
    /** 一次性的结果说明（成功或失败），展示在分组里。 */
    val message: String? = null,
    val messageOk: Boolean = true,
    /** 连接测试是否通过过；null = 还没测过。 */
    val tested: Boolean? = null,
    /**
     * 下载完成后等待用户确认的导入计划。
     *
     * 非空时设置页弹确认框——导入会覆盖本机数据与偏好，不能点一下就发生。
     */
    val pendingImport: ImportPlan? = null,
) {
    /** 配置是否完整到可以发起请求。 */
    val configured: Boolean
        get() = server.isNotBlank() && user.isNotBlank() && hasPassword
}

/**
 * 校园卡余额的界面状态。
 *
 * [bound] 指「本机有卡片登录态」；[balance] 为空表示已绑定但还没读到数字。
 * [error] 只在绑定/刷新失败时短暂存在，界面上据此给出「重新绑定」而不是一片空白。
 */
data class CardUi(
    val bound: Boolean = false,
    val balance: String = "",
    val name: String = "",
    val cardNo: String = "",
    val department: String = "",
    val validUntil: String = "",
    val at: Long = 0L,
    val busy: Boolean = false,
    val error: String? = null,
    /** 「该打开绑定页了」的计数器，用法同 [UiState.loginRequest]。 */
    val bindRequest: Long = 0L,
    val canRecharge: Boolean = false,
    val recharging: Boolean = false,
    val rechargeError: String? = null,
    val payRequest: Long = 0L,
    val payUrl: String = "",
) {
    /** 有数字可显示。 */
    val hasBalance: Boolean get() = balance.isNotBlank()
}

/**
 * 寝室电费的界面状态。
 *
 * [kwh] 是剩余电量（度），[money] 是剩余金额（元）—— 两个都存字符串，页面给的就是
 * 两位小数，原样展示。会话失效时不清掉上一次的数字，和校园卡一样：
 * 一个标得出「上次更新于…」的旧数，比一片空白有用。
 */
data class PowerUi(
    val building: String = "",
    val room: String = "",
    val kwh: String = "",
    val money: String = "",
    val subsidy: String = "",
    val subsidyMoney: String = "",
    val at: Long = 0L,
    val busy: Boolean = false,
    val error: String? = null,
    val dailyKwh: Double? = null,
    val daysLeft: Int? = null,
    val depleteDate: String = "",
    val forecastText: String = "",
    val sampleCount: Int = 0,
    val recentUsage: List<ZhydService.DailyUsage> = emptyList(),
    val devices: List<ZhydService.PowerDevice> = emptyList(),
    val canRecharge: Boolean = false,
    val recharging: Boolean = false,
    val rechargeError: String? = null,
    val payRequest: Long = 0L,
    val payUrl: String = "",
) {
    val hasData: Boolean get() = kwh.isNotBlank()
}

/**
 * 教务自动登录的界面状态。
 *
 * [enabled] 只看「本机有没有教务凭证」，与校园卡那份互不影响。
 * [busy] 覆盖「保存前真登录验证」的整段时间（含验证码识别）。
 */
data class EduAutoUi(
    val enabled: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val autoLogin: Boolean = false,
    val blockedReason: String = "",
    val testBusy: Boolean = false,
    val testOk: Boolean? = null,
    val testMessage: String? = null,
)

/**
 * 提醒（课前 15 分钟 / 电费不足 10 度 / 晚间查寝）与统一身份定期后台保活探针状态。
 */
data class NotifyUi(
    val classReminderOn: Boolean = false,
    val powerLowAlertOn: Boolean = false,
    val checkinReminderOn: Boolean = false,
    val keepAliveOn: Boolean = false,
    val keepAliveLastAt: Long = 0L,
    val keepAliveLastSummary: String = "",
    val notificationsAllowed: Boolean = false,
    val ignoringBatteryOptimizations: Boolean = false,
    val exactAlarmAllowed: Boolean = true,
    val keepAliveScheduled: Boolean = false,
    val watchdogScheduled: Boolean = false,
    val probeBusy: Boolean = false,
)

/**
 * 智能查寝（`xsfw.sec.lit.edu.cn`）界面状态。
 */
data class CheckinUi(
    val bound: Boolean = false,
    val busy: Boolean = false,
    val locating: Boolean = false,
    val signing: Boolean = false,
    val loaded: Boolean = false,
    val cqfs: String = "",
    val kqrq: String = "",
    val inDate: Boolean = false,
    val inTime: Boolean = false,
    val hasQd: Boolean = false,
    val qdsj: String = "",
    val isZcgs: Boolean = false,
    val isWg: Boolean = false,
    val isQj: Boolean = false,
    val isCqmd: Boolean = false,
    val canSign: Boolean = false,
    val statusText: String = "",
    val nearestName: String = "",
    val distanceMeters: Int? = null,
    val allowMeters: Int? = null,
    val inRange: Boolean? = null,
    val accuracyMeters: Int? = null,
    val at: Long = 0L,
    val message: String? = null,
    val messageErr: Boolean = false,
    val error: String? = null,
    val openWebRequest: Long = 0L,
)

/**
 * 澡堂用水码（`ecard.lit.edu.cn/bathroom`）界面状态。
 */
data class BathUi(
    val bound: Boolean = false,
    val busy: Boolean = false,
    val ordering: Boolean = false,
    val revoking: Boolean = false,
    val terminalsBusy: Boolean = false,
    val loaded: Boolean = false,
    val defaultCode: String = "",
    val selectedCode: String = "",
    val selectedSlot: String = "",
    val freeTerminals: Int? = null,
    val bathrooms: List<com.luolit.app.core.data.campus.BathService.Bathroom> = emptyList(),
    val activeOrder: com.luolit.app.core.data.campus.BathService.ActiveOrder? = null,
    val history: List<com.luolit.app.core.data.campus.BathService.HistoryOrder> = emptyList(),
    val at: Long = 0L,
    val message: String? = null,
    val messageErr: Boolean = false,
    val error: String? = null,
)

/**
 * WebDAV 网盘预设。
 *
 * 目前只有坚果云：它的地址、目录约定和「应用密码」这套说法已经踩过一遍坑，
 * 直接给一键套用，比让用户在四个输入框里猜地址省事。别的网盘走「自定义」——
 * 字段全部可编辑，预设只是替用户填一遍。
 */
enum class DavPreset(val label: String, val server: String, val directory: String) {
    Jianguoyun("坚果云", WebDav.JIANGUOYUN_URL, "/luolit"),
}

/** 检查更新的四种状态。 */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    /** 已是最新版本。 */
    data object UpToDate : UpdateState
    /** 发现新版本。 */
    data class Available(val info: UpdateInfo) : UpdateState
    data class Failed(val message: String) : UpdateState
}

enum class Route(val label: String) {
    Overview("概览"),
    Week("课表"),
    Exam("考试"),
    Grades("成绩"),
    Settings("设置"),
}

/**
 * 单一状态源：页面只读 [state]，所有动作走这个 ViewModel。
 *
 * 和旧版相比，登录状态不再是「Java 静态变量 + JS 轮询 /api/login/status」，
 * 而是登录页直接把 Cookie 交回来，拿不到就带上原因返回。
 */
open class TaskViewModel(
    private val store: Store,
    initialSystemDark: Boolean = false,
) : ViewModel() {

    /** 系统当前的深浅；只有 [ThemeMode.System] 会读它。Activity 重建/系统切换时由外层更新。 */
    private var systemDark = initialSystemDark

    private val initialThemeMode = loadThemeMode()

    private val _state = MutableStateFlow(
        UiState(
            dark = themeDark(initialThemeMode),
            themeMode = initialThemeMode,
            fontScale = FontScale.of(store.preference.fontScale),
            dockStyle = DockStyle.of(store.preference.dockStyle),
            uiStyle = UiStyle.of(store.preference.uiStyle),
            dynamicColor = store.preference.dynamicColor,
            seedColor = SeedPreset.of(store.preference.seedColor).id,
            amoled = store.preference.amoled,
            scheduleViewMode = if (store.preference.scheduleViewMode == "day") "day" else "week",
            hideEmptyWeekend = store.preference.hideEmptyWeekend,
            scheduleDays = store.preference.scheduleDays,
            haptics = store.preference.haptics,
            eduRefresh = AutoRefreshUi(
                enabled = store.preference.autoEduRefreshOn,
                minutes = store.preference.autoEduRefreshMinutes,
                at = store.preference.autoEduRefreshAt,
            ),
            cardRefresh = AutoRefreshUi(
                enabled = store.preference.autoCardRefreshOn,
                minutes = store.preference.autoCardRefreshMinutes,
                at = store.preference.autoCardRefreshAt,
            ),
            nameMode = NameMode.of(store.preference.nameMode),
            nickname = store.preference.nickname,
            nav = NavLayout.parse(store.preference.navOrder, store.preference.navHidden),
            overview = OverviewLayout.parse(store.preference.overviewOrder, store.preference.overviewHidden),
            manualExams = store.readManualExams(),
            card = CampusCardManager.readCard(store),
            power = CampusCardManager.readPower(store),
            eduAuto = EduAutoUi(enabled = store.session.secrets.has(SecretStore.Scope.Edu)),
            ssoAuto = CampusCardManager.readSsoAuto(store),
            notify = readNotifyUi(),
            dav = WebDavSyncManager.readDav(store),
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    /**
     * 当前页面。**刻意不放进 [UiState]**。
     *
     * 翻页是高频操作：路由一旦混进 UiState，每翻一页都会产生一个新状态对象，
     * 页面拿到的 `state` 因此都不相等，可见页面（含左右预组合的两页）整块重组 ——
     * 手指还在拖的时候就是明显掉帧。拆出来之后，翻页只影响 dock 那一小块。
     */
    private val _route = MutableStateFlow(Route.Overview)
    val route: StateFlow<Route> = _route.asStateFlow()

    /**
     * 刷新的互斥闸门。
     *
     * [UiState.refreshing] 只是「界面上要不要转圈」，拦不住点击：概览、课表、考试、
     * 成绩、设置五处都有刷新入口，设置页虽然会在刷新中禁用按钮，其余几处点得快
     * 就能连上两次。一次刷新要串行打几十个接口，重复一次不会更快，只会更容易被
     * 学校当成爬虫。—— 真正的闸门放在这里。
     */
    private val refreshGuard = AtomicBoolean(false)

    /**
     * 账号代际：登录、退出、完全退出各 +1。
     *
     * 一次刷新要跑几十秒。期间用户完全可能点「退出登录」—— 如果不做代际判断，
     * 那个还在飞的协程会把刚清掉的校园卡余额、刚作废的快照重新写回磁盘，
     * 用户下次启动又看见「上一个人的余额」。（`runCatching` 会连
     * CancellationException 一起吞掉，光靠 cancel 协程挡不住这条路径。）
     */
    private var sessionGeneration = 0

    /** 上一次「几秒后收回刷新标记」的协程，新的标记出现时要把旧的取消掉。 */
    private var clearMarkJob: Job? = null

    private val davManager = WebDavSyncManager(
        store = store,
        scope = viewModelScope,
        state = _state,
        onTouchPrefs = ::touchPrefs,
        onApplyRestoredPrefs = ::applyStoredPrefs,
        onEnsureVisibleRoute = {
            if (!_state.value.nav.isVisible(_route.value)) {
                _state.value.nav.visible.firstOrNull()?.let { _route.value = it }
            }
        },
    )

    private val cardManager = CampusCardManager(
        store = store,
        scope = viewModelScope,
        state = _state,
        sessionGen = { sessionGeneration },
        onUploadIfConfigured = { davManager.uploadIfConfigured() },
    )

    private val checkinManager = CheckinManager(
        store = store,
        scope = viewModelScope,
        state = _state,
        sessionGen = { sessionGeneration },
    )

    private val bathManager = BathManager(
        store = store,
        scope = viewModelScope,
        state = _state,
        sessionGen = { sessionGeneration },
        cardManager = cardManager,
    )

    private val eduAuthManager = EduAuthManager(
        store = store,
        scope = viewModelScope,
        state = _state,
        sessionGen = { sessionGeneration },
        onBumpGeneration = { sessionGeneration++ },
        onRefresh = { silent -> refresh(silent = silent) },
    )

    private val autoRefreshScheduler = AutoRefreshScheduler(
        store = store,
        scope = viewModelScope,
        state = _state,
        onTouchPrefs = ::touchPrefs,
        onRefreshEdu = { refresh(silent = true, withCard = false) },
        onRefreshCard = { cardManager.refreshCard() },
        onRefreshPower = {
            if (store.session.zhydBound || CasSso.hasTgc(CasSso.readIdsCookie())) {
                cardManager.fetchPower()
            }
        },
    )

    init {
        // 被隐藏的页面不能当启动页：上次若把「概览」藏了，这里落到第一个可见页
        val nav = _state.value.nav
        if (!nav.isVisible(_route.value)) nav.visible.firstOrNull()?.let { _route.value = it }
        _state.update { it.copy(bath = bathManager.initialUi()) }
        restore()
        // 定时刷新只在进程活着时跑：没有 WorkManager，进程没了就停。
        // 重启后第一次检查会拿开关记录的时间和系统时间比较，补上错过的那次。
        autoRefreshScheduler.start()
    }

    /** 成绩 Repository 等其他数据源写入快照后，重新同步全局只读状态。 */
    open fun reloadSnapshotFromStore() {
        val snapshot = store.readSnapshot()
        _state.update {
            it.copy(
                phase = when {
                    snapshot != null -> Phase.Ready
                    store.session.loggedIn -> Phase.Loading
                    else -> Phase.NeedLogin
                },
                snapshot = snapshot,
                readOnly = snapshot != null && !store.session.loggedIn,
                lastSyncAt = if (snapshot != null) store.dataAt else it.lastSyncAt,
                weekIndex = snapshot?.let(::weekIndexOfToday) ?: it.weekIndex,
            )
        }
    }

    fun restore() {
        val snapshot = store.readSnapshot()
        val loggedIn = store.session.loggedIn
        val now = System.currentTimeMillis()
        val cardAgeMin = if (store.cardAt > 0L) (now - store.cardAt) / 60_000 else -1L
        val powerAgeMin = if (store.powerAt > 0L) (now - store.powerAt) / 60_000 else -1L
        val idsKeys = AuthLog.cookieKeys(CasSso.readIdsCookie())
        AuthLog.record(
            "Restore",
            "cardBound=${store.session.cardBound} cardEver=${store.session.cardEverBound} zhydBound=${store.session.zhydBound} " +
                "cardAgeMin=$cardAgeMin powerAgeMin=$powerAgeMin ids=$idsKeys " +
                "ecard=${AuthLog.cookieKeys(store.session.cardCookie)} zhyd=${AuthLog.cookieKeys(store.session.zhydCookie)}",
        )
        // 失效标记与缓存一起判断：失效过但没缓存（比如清过数据）等于从没登录过
        val expired = store.session.sessionExpired && snapshot != null
        // 这次启动会不会触发一次全量刷新（下面 refresh 负责，卡片也一并在里面刷）
        val willRefresh = loggedIn &&
            (snapshot == null || (System.currentTimeMillis() - store.dataAt) / 1000 > 300)
        _state.update {
            when {
                loggedIn && snapshot != null -> it.copy(
                    phase = Phase.Ready,
                    snapshot = snapshot,
                    readOnly = false,
                    everExpired = false,
                    lastSyncAt = store.dataAt,
                    weekIndex = weekIndexOfToday(snapshot),
                )
                loggedIn -> it.copy(phase = Phase.Loading)
                // **有缓存、没登录态 = 只读浏览**，不管这个「没登录」是教务判失效，
                // 还是用户自己点的退出。旧实现只在「失效过」时认这条，于是同一个
                // 状态在退出后能看、重启后又被打回登录门，缓存等于白留。
                snapshot != null -> it.copy(
                    phase = Phase.Ready,
                    snapshot = snapshot,
                    readOnly = true,
                    everExpired = expired,
                    lastSyncAt = store.dataAt,
                    weekIndex = weekIndexOfToday(snapshot),
                )
                else -> it.copy(phase = Phase.NeedLogin, readOnly = false)
            }
        }
        if (willRefresh) refresh(silent = true)
        // 上次是被服务端判失效（不是用户主动退出）：存过教务密码就静默重登一次。
        if (!willRefresh && expired && store.session.secrets.has(SecretStore.Scope.Edu)) eduAuthManager.retryWithAuto()
        // 校园卡：绑过就顺手更新一次，但只在放了大半天没更新时才拉 ——
        // 每次启动都请求一次，就为了看一眼余额，没必要。
        // 已经在 refresh 里一起刷过时不要再来一次：两个请求打的是同一个页面。
        if (!willRefresh && store.session.cardBound && System.currentTimeMillis() - store.cardAt > CARD_STALE_MS) refreshCard()
        // 电费同理：有电费会话就刷新它；从没取过但绑过统一身份时也试一次
        // （第一次拿不到会话会写回错误，不会把校园卡判失效）
        if (!willRefresh &&
            System.currentTimeMillis() - store.powerAt > CARD_STALE_MS &&
            (store.session.zhydBound || store.session.cardEverBound)
        ) {
            cardManager.fetchPower()
        }

        // 统一身份不做开机静默重登：失效后由用户去设置里手动登录。
        // 新装的机器 / 清过数据的机器：本地没快照但配过网盘，自动拉一次。

        // 只在「确实什么都没有」时触发——有本地数据时自动下载会静默覆盖用户界面设置。
        if (snapshot == null && _state.value.dav.autoDownload && _state.value.dav.configured) {
            davDownload()
        }
        runCatching { ClassReminderScheduler.sync(store.appContext, store) }
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        _state.update { it.copy(checkin = checkinManager.initialUi()) }
        refreshBackgroundHealth()
    }

    // ------------------------------------------------------------------ WebDAV 同步

    /** 一键套用网盘预设（目前只有坚果云）。 */
    fun applyDavPreset(preset: DavPreset) = davManager.applyPreset(preset)

    /** 改服务器地址。只改存储、不立即联网；下次「测试连接」才验证。 */
    open fun setDavServer(value: String) = davManager.setServer(value)

    /** 远程目录。允许 `dav/luolit` 这种少前导斜杠的写法，拼接时由 [WebDav.remotePath] 补。 */
    open fun setDavDirectory(value: String) = davManager.setDirectory(value)

    open fun setDavUser(value: String) = davManager.setUser(value)

    open fun setDavFile(value: String) = davManager.setFile(value)

    /** 写应用密码。传空串 = 清除。密码只以「有没有」的形式进状态，从不回显明文。 */
    fun setDavPassword(value: String) = davManager.setPassword(value)

    open fun setDavAutoUpload(on: Boolean) = davManager.setAutoUpload(on)

    open fun setDavAutoDownload(on: Boolean) = davManager.setAutoDownload(on)

    /** 未登录时进「从网盘恢复」配置页。 */
    fun requestDavImport() = davManager.requestImport()

    /** 从「从网盘恢复」退回首屏。 */
    fun cancelDavImport() = davManager.cancelImport()

    /** 用当前填的配置探活。 */
    fun testDav() = davManager.test()

    private fun uploadIfConfigured() = davManager.uploadIfConfigured()

    /** 把本机数据打包上传（不含任何登录凭据）。 */
    fun davUpload() = davManager.upload()

    /** 从网盘下载，并先放进待确认状态。 */
    fun davDownload() = davManager.download()

    open fun davConfirmImport() = davManager.confirmImport(cardManager::loadCard)

    /** 测试入口：直接放入一份「已下载、待确认」的同步包。 */
    internal var pendingImportForTest: SyncBundle?
        get() = _state.value.dav.pendingImport?.bundle
        set(value) = davManager.setPendingImportForTest(value)

    open fun davCancelImport() = davManager.cancelPendingImport()

    open fun dismissDavMessage() = davManager.dismissMessage()

    // ------------------------------------------------------------------ 校园卡 & 寝室电费

    open fun requestCardBind() = cardManager.requestBind()

    open fun onCardCookie(cookie: String?) = cardManager.onCardCookie(cookie)

    /** 概览卡片上的刷新角标 / 设置页的「刷新余额」。 */
    open fun refreshCard() = cardManager.refreshCard()

    open fun rechargeCard(amount: Int) = cardManager.rechargeCard(amount)

    open fun consumeCardPayRequest() = cardManager.consumePayRequest()

    open fun onCardPayReturned() = cardManager.onCardPayReturned()

    open fun refreshPower() = cardManager.fetchPower()

    open fun rechargePower(amount: String, roomId: String) = cardManager.rechargePower(amount, roomId)

    open fun consumePowerPayRequest() = cardManager.consumePowerPayRequest()

    open fun onPowerPayReturned() = cardManager.onPowerPayReturned()

    /* ---------------- 教务自动登录 ---------------- */

    open fun saveEduAuto(account: String, password: String) = eduAuthManager.saveAuto(account, password)

    open fun saveEduLocal(account: String, password: String) = eduAuthManager.saveLocalOnly(account, password)

    open fun disableEduAuto() = eduAuthManager.disableAuto()

    open fun saveSsoAuto(account: String, password: String) = cardManager.saveSsoCredentials(account, password)

    open fun setSsoAutoLogin(on: Boolean) = cardManager.setSsoAutoLogin(on)

    open fun simulateSsoOffline() = cardManager.simulateSsoOffline()

    open fun testSsoAutoLogin() = cardManager.testSsoAutoLogin()

    open fun disableSsoAuto() = cardManager.clearSsoCredentials()

    open fun unbindCard() = cardManager.unbind()

    open fun consumeCardBindRequest() = cardManager.consumeBindRequest()

    /* ---------------- 提醒与统一身份后台保活探针 ---------------- */

    private fun readNotifyUi(probeBusy: Boolean = false): NotifyUi {
        val health = runCatching { BackgroundHealth.check(store.appContext) }
            .getOrDefault(BackgroundHealth.Snapshot())
        return NotifyUi(
            classReminderOn = store.preference.classReminderOn,
            powerLowAlertOn = store.preference.powerLowAlertOn,
            checkinReminderOn = store.preference.checkinReminderOn,
            keepAliveOn = store.preference.keepAliveOn,
            keepAliveLastAt = store.preference.keepAliveLastAt,
            keepAliveLastSummary = store.preference.keepAliveLastSummary,
            notificationsAllowed = health.notificationsAllowed,
            ignoringBatteryOptimizations = health.ignoringBatteryOptimizations,
            exactAlarmAllowed = health.exactAlarmAllowed,
            keepAliveScheduled = health.keepAliveScheduled,
            watchdogScheduled = health.watchdogScheduled,
            probeBusy = probeBusy,
        )
    }

    open fun refreshBackgroundHealth() {
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        _state.update { it.copy(notify = readNotifyUi(probeBusy = it.notify.probeBusy)) }
    }

    /* ---------------- 智能查寝 ---------------- */

    open fun refreshCheckin(withLocation: Boolean = false) = checkinManager.refreshStatus(withLocation)

    open fun locateCheckin() = checkinManager.locateNow()

    open fun submitCheckin() = checkinManager.submitCheckin()

    open fun openCheckinWeb() = checkinManager.requestOpenWeb()

    open fun consumeCheckinWebRequest() = checkinManager.consumeOpenWebRequest()

    open fun onCheckinWebResult(ok: Boolean) = checkinManager.onWebFinished(ok)

    /* ---------------- 澡堂用水码 ---------------- */

    open fun refreshBath() = bathManager.refresh()

    open fun setBathDefaultRoom(code: String) = bathManager.setDefaultBathroom(code)

    open fun selectBathRoom(code: String) = bathManager.selectBathroom(code)

    open fun selectBathSlot(slot: String) = bathManager.selectSlot(slot)

    open fun orderBath(code: String, slot: String) = bathManager.order(code, slot)

    open fun revokeBath(orderNo: String) = bathManager.revoke(orderNo)

    open fun setCheckinReminder(on: Boolean) {
        store.preference.checkinReminderOn = on
        if (on) runCatching { AppNotifier.ensureChannels(store.appContext) }
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        _state.update {
            it.copy(
                notify = readNotifyUi(probeBusy = it.notify.probeBusy),
                toast = if (on) {
                    if (AppNotifier.canPostNotifications(store.appContext)) {
                        "已开启晚间 20:35 查寝提醒"
                    } else {
                        "已开启查寝提醒，请授予通知权限"
                    }
                } else {
                    "已关闭晚间查寝提醒"
                },
            )
        }
    }

    open fun setClassReminder(on: Boolean) {
        store.preference.classReminderOn = on
        if (on) runCatching { AppNotifier.ensureChannels(store.appContext) }
        runCatching { ClassReminderScheduler.sync(store.appContext, store) }
        _state.update {
            it.copy(
                notify = readNotifyUi(probeBusy = it.notify.probeBusy),
                toast = if (on) {
                    if (AppNotifier.canPostNotifications(store.appContext)) {
                        "已开启课前 15 分钟提醒"
                    } else {
                        "已开启课前提醒，请授予通知权限"
                    }
                } else {
                    "已关闭课前提醒"
                },
            )
        }
    }

    open fun setPowerLowAlert(on: Boolean) {
        store.preference.powerLowAlertOn = on
        if (on) runCatching { AppNotifier.ensureChannels(store.appContext) }
        _state.update {
            it.copy(
                notify = readNotifyUi(probeBusy = it.notify.probeBusy),
                toast = if (on) {
                    if (AppNotifier.canPostNotifications(store.appContext)) {
                        "已开启低于 10 度电费提醒"
                    } else {
                        "已开启电费提醒，请授予通知权限"
                    }
                } else {
                    "已关闭低电费提醒"
                },
            )
        }
    }

    open fun setKeepAlive(on: Boolean) {
        store.preference.keepAliveOn = on
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        _state.update {
            it.copy(
                notify = readNotifyUi(probeBusy = it.notify.probeBusy),
                toast = if (on) "已开启统一身份后台保活探针（每 15 分钟）" else "已关闭统一身份后台保活探针",
            )
        }
    }

    open fun runKeepAliveNow() {
        if (_state.value.notify.probeBusy) return
        val gen = sessionGeneration
        _state.update { it.copy(notify = it.notify.copy(probeBusy = true)) }
        viewModelScope.launch {
            val result = runCatching {
                KeepAliveProbeJob.runProbe(store.appContext, store, source = "manual")
            }
            if (gen != sessionGeneration) return@launch
            val summary = result.getOrNull()?.summary
            _state.update {
                it.copy(
                    card = CampusCardManager.readCard(store),
                    power = cardManager.loadPower(it.power),
                    notify = readNotifyUi(probeBusy = false),
                    toast = if (summary != null) "探针完成：$summary" else "探针执行失败",
                )
            }
        }
    }

    open fun setRoute(route: Route) {
        // 隐藏的页面不能成为当前页：页面内跳转的目标可能刚被用户藏起来
        if (!_state.value.nav.isVisible(route)) return
        if (_route.value == route) return
        _route.value = route
        // 唯一需要连带改全局状态的情况：还没定位到本周时进课表，补一次周次。
        // 其余切页不碰 _state，避免把「翻页」变成「整页重组」。
        if (route == Route.Week && _state.value.weekIndex == 0) {
            _state.update { it.copy(weekIndex = weekIndexOfToday(it.snapshot)) }
        }
    }

    open fun onRoute(route: Route) = setRoute(route)

    open fun onGradeQuery(query: String) = _state.update { it.copy(gradeQuery = query) }

    /** 「成绩」页切换学期；空串表示回到「全部学期」。 */
    open fun onGradeTerm(code: String) = _state.update { it.copy(gradeTerm = code) }

    /** 「考试」页切换学期：code 为空串表示全部学期。 */
    open fun onExamTerm(code: String) = _state.update { it.copy(examTerm = code) }

    /**
     * 新增或修改一条手动考试。id 为空视为新增。
     *
     * 直接落盘：这类记录是用户手敲的，丢一次就要重敲一遍，不能等「退出时统一保存」。
     */
    open fun saveManualExam(exam: Exam) {
        // 手动考试只存本地，和登录态无关：只读浏览时也允许记
        // 用「列表里有没有这个 id」判断新增/修改：id 可能在界面层就已经生成，
        // 拿 exam.id 是否为空当判据会把新增说成「已保存修改」。
        val isNew = _state.value.manualExams.none { it.id == exam.id }
        val entry = exam.copy(id = exam.id.ifBlank { ManualExam.newId() }, manual = true)
        val list = (_state.value.manualExams.filterNot { it.id == entry.id } + entry)
            .sortedWith(compareBy({ it.date }, { it.startMinute }, { it.course }))
        store.writeManualExams(list)
        _state.update {
            it.copy(manualExams = list, toast = if (isNew) "已添加考试" else "已保存修改")
        }
        // 考试也是同步包的一部分：改完立即按开关推一次，别等下一次刷新
        uploadIfConfigured()
    }

    open fun deleteManualExam(id: String) {
        if (id.isBlank()) return
        val list = _state.value.manualExams.filterNot { it.id == id }
        store.writeManualExams(list)
        _state.update { it.copy(manualExams = list, toast = "已删除这场考试") }
        uploadIfConfigured()
    }

    /** 拉起登录页：只转一次计数，界面监听 [UiState.loginRequest] 去开登录页。 */
    open fun requestLogin() = _state.update { it.copy(loginRequest = it.loginRequest + 1) }

    /**
     * 界面消费完 [UiState.loginRequest] 后**必须调用**：把计数归零。
     *
     * 计数器只增不减的话，进程重启 / Activity 重建后 `LaunchedEffect(loginRequest)`
     * 重新执行，`> 0` 仍成立 → 登录页自己弹出来，看起来就像「点刷新自动登录」。
     */
    open fun consumeLoginRequest() = _state.update { it.copy(loginRequest = 0L) }

    open fun onWeek(index: Int) = _state.update {
        val size = it.snapshot?.data?.weeks?.size ?: 0
        if (size == 0) it else it.copy(weekIndex = index.coerceIn(0, size - 1))
    }

    open fun jumpToWeekOfToday() = _state.update {
        it.copy(weekIndex = weekIndexOfToday(it.snapshot))
    }

    /**
     * 读取外观模式。
     *
     * 旧版存的是「模式 + 亮色主题 + 暗色主题」三件套，还更早存过一个主题名。
     * 迁移规则只有一句：**当时屏幕上是深色，现在还深色；其余一律落到亮色**。
     * 空串表示还没迁移过，用旧主题名翻译一次后写回。
     */
    private fun loadThemeMode(): ThemeMode {
        val raw = store.preference.themeMode.trim()
        if (raw.isEmpty()) {
            val mode = if (legacyDark(store.preference.legacyTheme)) ThemeMode.Dark else ThemeMode.Light
            store.preference.themeMode = mode.name
            store.preference.clearLegacyTheme()
            return mode
        }
        return when (raw.lowercase()) {
            "dark" -> ThemeMode.Dark
            "light" -> ThemeMode.Light
            "system" -> ThemeMode.System
            // 旧版有一段时间把主题名直接写进了模式字段
            else -> if (legacyDark(raw)) ThemeMode.Dark else ThemeMode.Light
        }.also { store.preference.themeMode = it.name }
    }

    /** 模式 + 系统深浅 → 当前实际该用深色还是浅色。 */
    private fun themeDark(mode: ThemeMode): Boolean = when (mode) {
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
        ThemeMode.System -> systemDark
    }

    private fun legacyDark(name: String?): Boolean = when (name?.trim()?.lowercase()) {
        "frappe", "macchiato", "mocha", "dracula", "dark" -> true
        else -> false
    }

    /**
     * 切外观模式。落盘用旧键 `themeMode`，值扩展出 System；同步包格式不用改。
     */
    open fun setThemeMode(mode: ThemeMode) {
        store.preference.themeMode = mode.name
        touchPrefs()
        _state.update { it.copy(themeMode = mode, dark = themeDark(mode)) }
    }

    /** 兼容旧入口：深色开关等价于显式选 Dark / Light。 */
    open fun setDark(dark: Boolean) {
        setThemeMode(if (dark) ThemeMode.Dark else ThemeMode.Light)
    }

    open fun toggleDark() = setDark(!_state.value.dark)

    /**
     * 系统深浅变化。只有「跟随系统」时才改当前深浅；显式选了浅/深的用户不受影响。
     */
    open fun onSystemDark(dark: Boolean) {
        if (systemDark == dark) return
        systemDark = dark
        if (_state.value.themeMode == ThemeMode.System) {
            _state.update { it.copy(dark = dark) }
        }
    }

    open fun setFontScale(value: FontScale) {
        store.preference.fontScale = value.name
        touchPrefs()
        _state.update { it.copy(fontScale = value) }
    }

    /** dock 外观是设备偏好，切换后立即落盘，不必等退出。 */
    open fun setDockStyle(style: DockStyle) {
        store.preference.dockStyle = style.name
        touchPrefs()
        _state.update { it.copy(dockStyle = style) }
    }

    open fun setUiStyle(style: UiStyle) {
        store.preference.uiStyle = style.id
        touchPrefs()
        _state.update { it.copy(uiStyle = style) }
    }

    open fun setDynamicColor(on: Boolean) {
        store.preference.dynamicColor = on
        touchPrefs()
        _state.update { it.copy(dynamicColor = on) }
    }

    open fun setSeedColor(id: String) {
        val preset = SeedPreset.of(id)
        store.preference.seedColor = preset.id
        touchPrefs()
        _state.update { it.copy(seedColor = preset.id) }
    }

    open fun setAmoled(on: Boolean) {
        store.preference.amoled = on
        touchPrefs()
        _state.update { it.copy(amoled = on) }
    }

    open fun setScheduleViewMode(mode: String) {
        val clean = if (mode == "day") "day" else "week"
        store.preference.scheduleViewMode = clean
        touchPrefs()
        _state.update { it.copy(scheduleViewMode = clean) }
    }

    open fun setHideEmptyWeekend(on: Boolean) {
        store.preference.hideEmptyWeekend = on
        touchPrefs()
        _state.update { it.copy(hideEmptyWeekend = on) }
    }

    open fun setScheduleDays(days: Int) {
        val clean = if (days == 7) 7 else 5
        store.preference.scheduleDays = clean
        touchPrefs()
        _state.update { it.copy(scheduleDays = clean) }
    }

    open fun setRouteHint(routeId: String?) {
        val clean = routeId?.trim()?.takeIf { it.isNotEmpty() } ?: return
        _state.update { it.copy(routeHint = clean) }
    }

    open fun consumeRouteHint() {
        if (_state.value.routeHint != null) {
            _state.update { it.copy(routeHint = null) }
        }
    }

    /** 触感反馈同样是设备偏好：开关一拨，下一次点击就生效。 */
    /**
     * 定时刷新开关。scope 只有 `edu` / `card` 两种，两套账户各一套。
     */
    open fun setAutoRefresh(scope: String, on: Boolean) = autoRefreshScheduler.setEnabled(scope, on)

    /** 改间隔。改完重新计时，避免刚改完就立刻触发一次。 */
    open fun setAutoRefreshMinutes(scope: String, minutes: Int) = autoRefreshScheduler.setMinutes(scope, minutes)

    open fun setHaptics(on: Boolean) {
        store.preference.haptics = on
        touchPrefs()
        _state.update { it.copy(haptics = on) }
    }

    /** 概览称呼在「真实姓名 / 昵称」之间切换。 */
    open fun setNameMode(mode: NameMode) {
        store.preference.nameMode = mode.name
        touchPrefs()
        _state.update { it.copy(nameMode = mode) }
    }

    /**
     * 改昵称。空串是合法值（等于「不设昵称」，概览回落成「同学」），
     * 所以这里不做 ifBlank 兜底，只在写盘时 trim。
     */
    open fun setNickname(value: String) {
        val name = value.trim()
        store.preference.nickname = name
        touchPrefs()
        _state.update { it.copy(nickname = name) }
    }

    /**
     * 记录「设备偏好变过」。
     *
     * 每次改主题 / 字号 / dock / 触感 / 排布都调一次，给同步包标 `prefAt`。它不参与自动合并
     * （偏好没有可靠的合并规则），只让界面能说清「云端那份设置是什么时候的」。
     */
    private fun touchPrefs() {
        store.preference.prefAt = System.currentTimeMillis()
    }

    /* ---- 导航排布 ---------------------------------------------------- */

    /** 把某一页上移 / 下移一格。越界时什么也不做。 */
    open fun moveRoute(route: Route, up: Boolean) = updateNav { it.moved(route, up) }

    /** 显示 / 隐藏某一页。设置页不参与隐藏，调用会被 [NavLayout.withVisible] 挡回。 */
    open fun setRouteVisible(route: Route, visible: Boolean) = updateNav { it.withVisible(route, visible) }

    /** 恢复默认顺序，并把藏起来的页面全部放出来。 */
    open fun resetNav() = updateNav { NavLayout.Default }

    /**
     * 排布变更的统一出口：先落盘、再改状态、最后把当前页挪出被隐藏的那一页。
     *
     * 三步的顺序不能换：若先改状态，[setRoute] 里那句「不可见就返回」会把跳转吃掉，
     * 界面就停在刚被藏起来的那一页上，而 dock 里已经没有它的入口了 —— 只能靠侧滑找回。
     */
    private fun updateNav(block: (NavLayout) -> NavLayout) {
        val next = block(_state.value.nav)
        if (next == _state.value.nav) return
        store.preference.navOrder = next.encodeOrder()
        touchPrefs()
        store.preference.navHidden = next.encodeHidden()
        _state.update { it.copy(nav = next) }
        if (!next.isVisible(_route.value)) {
            next.visible.firstOrNull()?.let { _route.value = it }
        }
    }

    /* ---- 概览卡片排布 ------------------------------------------------ */

    /** 把某张卡上移 / 下移一格。 */
    open fun moveOverviewSection(section: OverviewSection, up: Boolean) =
        updateOverview { it.moved(section, up) }

    /** 显示 / 隐藏某张卡。最后一张关不掉，调用会被 [OverviewLayout.withVisible] 挡回。 */
    open fun setOverviewSectionVisible(section: OverviewSection, visible: Boolean) =
        updateOverview { it.withVisible(section, visible) }

    /** 恢复默认顺序，并把藏起来的卡全部放出来。 */
    open fun resetOverview() = updateOverview { OverviewLayout.Default }

    /**
     * 卡片排布变更的统一出口：先落盘再改状态。
     *
     * 与 [updateNav] 不同，这里不用管当前页 —— 卡片排布不影响路由，
     * 概览页就地重组，用户拖上去的那张卡立刻出现在新位置。
     */
    private fun updateOverview(block: (OverviewLayout) -> OverviewLayout) {
        val next = block(_state.value.overview)
        if (next == _state.value.overview) return
        store.preference.overviewOrder = next.encodeOrder()
        touchPrefs()
        store.preference.overviewHidden = next.encodeHidden()
        _state.update { it.copy(overview = next) }
    }

    open fun consumeToast() = _state.update { it.copy(toast = null) }

    /** 手动检查更新：拉 Gitee Releases，与当前版本比较。 */
    open fun checkUpdate(currentVersion: String) {
        _state.update { it.copy(updateState = UpdateState.Checking) }
        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { UpdateChecker.latest() }
                if (info == null) {
                    _state.update {
                        it.copy(updateState = UpdateState.Failed("还没有发布过版本"))
                    }
                    return@launch
                }
                _state.update {
                    it.copy(
                        updateState = if (compareVersions(info.version, currentVersion) > 0) {
                            UpdateState.Available(info)
                        } else {
                            UpdateState.UpToDate
                        },
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(updateState = UpdateState.Failed(e.message ?: "检查更新失败"))
                }
            }
        }
    }

    open fun dismissUpdateState() = _state.update { it.copy(updateState = UpdateState.Idle) }

    open fun onLoginResult(cookie: String?) {
        if (cookie.isNullOrBlank() || !cookie.contains("JSESSIONID")) {
            // 只剩只读数据的人点「重新登录」又取消了：不要把已有数据一起收走
            _state.update {
                if (it.snapshot != null) {
                    it.copy(
                        phase = Phase.Ready,
                        readOnly = true,
                        toast = "登录没有完成，仍在只读浏览",
                    )
                } else {
                    it.copy(phase = Phase.NeedLogin, toast = "没有拿到登录态，请重试")
                }
            }
            return
        }
        AuthLog.record("EduLogin", "onLoginResult keys=${AuthLog.cookieKeys(cookie)}")
        store.session.cookie = cookie
        store.session.sessionExpired = false
        store.clearData()
        // 换了账号：上一个账号还在飞的刷新结果不能再落到这个账号上
        sessionGeneration++
        _state.update {
            it.copy(
                phase = Phase.Loading,
                snapshot = null,
                readOnly = false,
                everExpired = false,
                toast = "登录成功",
            )
        }
        refresh(silent = false)
    }

    /**
     * 「退出登录」：**只退账号**，不回初始登录页。
     *
     * 教务 / 一卡通的登录态清掉，但**本地缓存与 WebDAV 配置都留着** —— 用户说过
     * 「有 webdav 还是能用的」：退出账号后依然可以浏览缓存、手动上传/下载、
     * 刷新时走 WebDAV 兜底。强制回登录门等于把还能用的数据挡在门外。
     *
     * 要连本地数据一起清空、回到初始登录页，用 [fullLogout]。
     */
    open fun logout() {
        AuthLog.record("Lifecycle", "logout")
        // **两个账号一起退**：教务 + 智慧洛理。用户点的是「退出登录」，不是「退出教务」——
        // 留着另一个账号的 cookie 与余额，等于把上一个人的一卡通留在设备上。
        //
        // 清的是「登录信息」，不是「数据」：快照、手动考试、WebDAV 配置、设备偏好全留，
        // 退出后仍能浏览缓存、手动上传下载。
        store.session.clearCookie()
        // 校园卡与电费清一整份（含余额、房间号与电量缓存）：只清 cookie 而把数字
        // 留在盘上的话，换个人登录仍能看到上一个人的消费余额与宿舍房号 —— [Store.clearAll]
        // 的注释与 README 都写明了这条。
        store.clearCard()
        store.clearPower()
        store.clearCheckin()
        // 主动退出登录 = 不再自动登录：两套密码一起清，否则下次开屏又静默登回去了
        store.session.secrets.forgetAll()
        // 姓名/学号也是账号信息：留着就还能在盘上看到「上一个登录的人是谁」
        store.session.userName = ""
        store.session.userId = ""
        store.session.sessionExpired = false
        // 账号都退了，定时刷新也一并停掉；凭证已清，不会再有静默登录
        store.preference.autoEduRefreshOn = false
        store.preference.autoCardRefreshOn = false
        // **WebView 的 cookie 罐是另外一份会话**：不清它，下次点「登录」WebView 会带着
        // 旧 JSESSIONID 直接跳回内网，用户根本没机会输密码，看起来像「退出没生效」。
        WebSession.clear()
        // 正在飞的刷新结果一律作废（见 [sessionGeneration]）
        sessionGeneration++
        _state.update {
            val hasCache = it.snapshot != null
            it.copy(
                // 没有缓存可看时不要硬撑在 Ready：那会停在一张空页面，而且再也没有数据来源
                phase = if (hasCache) Phase.Ready else Phase.NeedLogin,
                readOnly = hasCache,
                everExpired = false,
                card = CardUi(),
                power = PowerUi(),
                checkin = CheckinUi(),
                bath = BathUi(),
                eduAuto = EduAutoUi(),
                ssoAuto = EduAutoUi(),
                eduRefresh = it.eduRefresh.copy(enabled = false),
                cardRefresh = it.cardRefresh.copy(enabled = false),
                toast = if (hasCache) "已退出登录，仍可浏览本地数据" else "已退出登录",
            )
        }
    }

    /**
     * 「完全退出」：清登录信息 + 本地数据 + WebDAV 配置，回到初始登录页。
     *
     * 与 [logout] 的区别：这个会把网盘配置一并抹掉（含 Keystore 加密的应用密码），
     * 并丢弃缓存，让 App 回到刚安装时的状态。设备偏好（主题、字号、页面排布）仍保留
     * —— 那是设备设置，不是账号数据。
     */
    open fun fullLogout() {
        AuthLog.record("Lifecycle", "fullLogout")
        val dark = _state.value.dark
        val themeMode = _state.value.themeMode
        val fontScale = _state.value.fontScale
        val dockStyle = _state.value.dockStyle
        val uiStyle = _state.value.uiStyle
        val dynamicColor = _state.value.dynamicColor
        val seedColor = _state.value.seedColor
        val amoled = _state.value.amoled
        val scheduleViewMode = _state.value.scheduleViewMode
        val hideEmptyWeekend = _state.value.hideEmptyWeekend
        val scheduleDays = _state.value.scheduleDays
        val nav = _state.value.nav
        val overview = _state.value.overview
        val haptics = _state.value.haptics
        val nameMode = _state.value.nameMode
        val nickname = _state.value.nickname
        store.clearAll()
        store.clearDav()
        // 连 WebView 的会话一起清：完全退出之后点「登录」必须重新输密码
        WebSession.clear()
        runCatching { ClassReminderScheduler.sync(store.appContext, store) }
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        sessionGeneration++
        _route.value = nav.visible.firstOrNull() ?: Route.Overview
        _state.update {
            UiState(
                phase = Phase.NeedLogin,
                dark = dark,
                themeMode = themeMode,
                fontScale = fontScale,
                dockStyle = dockStyle,
                uiStyle = uiStyle,
                dynamicColor = dynamicColor,
                seedColor = seedColor,
                amoled = amoled,
                scheduleViewMode = scheduleViewMode,
                hideEmptyWeekend = hideEmptyWeekend,
                scheduleDays = scheduleDays,
                haptics = haptics,
                nameMode = nameMode,
                nickname = nickname,
                nav = nav,
                overview = overview,
                notify = readNotifyUi(),
                toast = "已完全退出，本地数据与网盘配置已清除",
            )
        }
    }

    /**
     * 刷新。
     *
     * **顺序**：教务 + 一卡通都是「实时账户」，谁还活着就用谁拉最新数据；
     * 拉到之后顺手推到 WebDAV（如果用户开了自动上传），保证云端永远是最新一份。
     * 两个账户都失效/没登录时，才落到 WebDAV —— 那是兜底，不是默认路径。
     *
     * **状态机**（[RefreshState]）：
     *  - 任一账户能刷成功 → [RefreshState.Ok]（对号）
     *  - **登录过但失效**（异常）→ [RefreshState.Warn]（黄三角 + 展开原因）
     *  - 从没登录过、也没缓存 → 不算异常，回登录门
     *  - 云端兜底成功 → 不显示对号（说明教务没登录），按「提示」处理
     */
    open fun refresh(silent: Boolean = false, withCard: Boolean = true) {
        // **互斥**：一次刷新要串行打几十个接口（枚举学期 + 每学期一次日历 + 成绩），
        // 连点两下就并发跑两遍，不会更快，只会更容易被学校当成爬虫。
        //
        // 被挡下的若是手动点击，至少要把转圈点亮 —— 启动时那次静默刷新可能正在跑，
        // 用户这时点刷新，如果一点反馈都没有，看上去就是「按钮坏了」。收尾由正在
        // 跑的那次负责（它结束时会写 refreshing = false）。
        if (!refreshGuard.compareAndSet(false, true)) {
            if (!silent) _state.update { it.copy(refreshing = true) }
            return
        }

        // silent = 启动 / 登录后的自动刷新：**不点亮按钮、不弹黄三角**。
        // 不区分的话，每次冷启动都会先闪一圈「更新中」，再闪一条「登录态已失效」，
        // 而用户既没点刷新、也没做错什么。
        if (!silent) {
            _state.update {
                it.copy(
                    refreshing = true,
                    error = null,
                    refreshMark = RefreshMark.None,
                    refreshReason = null,
                )
            }
        }

        viewModelScope.launch {
            try {
                val gen = sessionGeneration
                // 刷新时先给「该登录但会话已失效」的账户一次静默登录机会。
                // 用户主动退出后凭证已被清掉，因此这里不会把账户又登回去。
                eduAuthManager.autoLoginMissing()
                if (gen != sessionGeneration) return@launch

                val cookie = store.session.cookie
                // 定时刷新可以只刷教务：这时不要把校园卡的 cookie 带进来，也不要它参与成败判定
                val cardCookie = if (withCard) store.session.cardCookie else ""
                val idsCookie = if (withCard) CasSso.readIdsCookie() else ""
                val hasJw = cookie.isNotBlank()
                val hasCard = withCard && (
                    cardCookie.isNotBlank() ||
                        (store.session.cardEverBound && (CasSso.hasTgc(idsCookie) || CasAutoAuth.canAttempt(store)))
                    )

                if (!hasJw && !hasCard) {
                    // 两个账户都没有：**故意延迟 800ms 再切状态** —— 让「转圈」至少可见一下。
                    // 否则点击后瞬间从 ⟳ → Idle，用户以为按钮没反应。
                    //
                    // 「没有登录态」有两种，用词必须分开（用户明确要求过，别含糊）：
                    //  - **登录已失效**：服务端把 cookie 判掉了（sessionExpired / 绑过卡却读不到余额）；
                    //  - **未登录**：本机根本没有登录数据 —— 主动退出、从没登录、刚解绑。
                    delay(800)
                    // 这 800ms 里用户可能已经登录成功：那就别再按「没登录」写状态
                    if (gen != sessionGeneration) return@launch
                    val expired = store.session.sessionExpired || store.session.cardEverBound
                    _state.update {
                        val hasCache = it.snapshot != null
                        it.copy(
                            refreshing = false,
                            readOnly = hasCache,
                            everExpired = expired && hasCache,
                            refreshMark = when {
                                silent -> it.refreshMark
                                expired -> RefreshMark.Warn
                                else -> RefreshMark.Notice
                            },
                            // **手动刷新一定要给一句原因**：主动退出后下拉，旧实现转一圈
                            // 就没了，用户完全不知道「为什么没更新」。
                            refreshReason = when {
                                silent -> it.refreshReason
                                expired -> "登录已失效"
                                else -> "未登录"
                            },
                        )
                    }
                    // 兜底只在「确实失效」时做：主动退出的人刚看过本地数据，
                    // 再拿云端那份盖一遍，只会把更新的数据换成更旧的。
                    if (expired) davManager.fetchFallback(cardManager::loadCard)
                    if (!silent) clearMarkLater()
                    return@launch
                }

                val jwResult = if (hasJw) {
                    runCatching { withContext(Dispatchers.IO) { DataService.build(cookie) } }
                        .onFailure {
                            AuthLog.record("Refresh", "jwError auth=${(it as? ApiException)?.auth} msg=${it.message}")
                            if ((it as? ApiException)?.auth == true) { store.session.clearCookie(); store.session.sessionExpired = true }
                        }
                } else {
                    Result.failure(ApiException(true, "教务未登录"))
                }
                val jwAuthFailed = (jwResult.exceptionOrNull() as? ApiException)?.auth == true
                val snapshot = jwResult.getOrNull()
                // 拉数据这段时间里用户退出了：这次结果已经作废，别往盘上写
                if (gen != sessionGeneration) return@launch
                // 一卡通单独刷余额（不管教务成败）。先走 fetchOrRenewCard 尝试 CAS 静默续签；
                // 若仍提示 auth = true，**保留异常**，让界面能如实检测到「登录失效」。
                val cardResult = if (hasCard) {
                    runCatching { cardManager.fetchOrRenewCard(cardCookie, idsCookie) }
                } else {
                    // 「从未绑定」不是「登录失效」，用 auth=false 免得被算进 cardAuthFailed
                    Result.failure(ApiException(false, "校园卡未绑定"))
                }
                val cardOk = cardResult.isSuccess
                // 只有真的绑过、且请求返回 auth 错误，才算「登录失效」
                val cardAuthFailed = hasCard && (cardResult.exceptionOrNull() as? ApiException)?.auth == true
                // 卡片也请求完了，再确认一次代际。**落盘统一放到这道检查之后**：
                // 否则「退出登录」与「刷新」撞车时，刚被 clearCard 清掉的余额会在这里被写回去。
                if (gen != sessionGeneration) return@launch
                cardResult.getOrNull()?.let { info ->
                    store.importCard(
                        SyncCard(info.balance, info.name, info.cardNo, info.department, info.validUntil, System.currentTimeMillis()),
                    )
                }
                if (cardAuthFailed) {
                    val idsKeys = AuthLog.cookieKeys(CasSso.readIdsCookie())
                    AuthLog.record("Refresh", "cardAuthFailed ids=$idsKeys")
                    // 和 fetchCard() 保持一致：清 cookie、留余额数字、界面给「重新绑定」
                    store.session.cardCookie = ""
                } else if (hasCard && !cardOk) {
                    AuthLog.record("Refresh", "cardError=${cardResult.exceptionOrNull()?.message}")
                }

                // **状态判定：只看「期望登录」的账户，它们这次全刷成功才对号；
                // 只要有一个期望登录的账户刷失败，就 ⚠ 黄三角 + 原因。**
                //
                // 「期望登录」≠「当前有 cookie」：账户失效后 cookie 当场被清掉，
                // 如果只看 cookie，失效的账户会被当成「从未登录」排除在判定外，
                // 剩下那个账户的成功就把失效的事盖成对勾了。所以：
                //  - 教务：有 cookie 或 sessionExpired=true（失效标记还在）都算期望登录；
                //  - 一卡通：有 cookie 或 cardEverBound=true（这台设备绑过）都算期望登录。
                // 用户主动退出/解绑会把标记清掉，那时才算「真的没登录」。
                val jwExpected = hasJw || store.session.sessionExpired
                val cardExpected = withCard && (hasCard || store.session.cardEverBound)
                val jwFailed = jwExpected && snapshot == null
                val cardFailed = cardExpected && !cardOk
                val anyFailure = jwFailed || cardFailed
                val anySuccess = (hasJw && snapshot != null) || cardOk

                // 刷新胶囊是「从图标左边长出来的一句话」，宽度有限：这里只放结论
                // （映射见 [refreshReasonLabel]）。具体异常（HTTP 码、超时页面）留在 [detail]，
                // 由错误页整句摊开 —— 旧实现把「教务登录已失效，请重新登录」直接塞进胶囊，
                // 在平板上会一路顶到屏幕左边，还夹着不该出现的动作提示。
                val reason = refreshReasonLabel(
                    jwFailed = jwFailed,
                    cardFailed = cardFailed,
                    jwAuthFailed = jwAuthFailed,
                    cardAuthFailed = cardAuthFailed,
                )
                val detail = buildList {
                    if (jwFailed) jwResult.exceptionOrNull()?.message?.let { add(it) }
                    if (cardFailed) cardResult.exceptionOrNull()?.message?.let { add(it) }
                }.joinToString("；")

                // 数据层照常：刷到的就落盘
                if (snapshot != null) {
                    withContext(Dispatchers.IO) { store.writeSnapshot(snapshot) }
                    store.session.sessionExpired = false
                    runCatching { ClassReminderScheduler.sync(store.appContext, store) }
                }
                _state.update {
                    val hasCache = (snapshot ?: it.snapshot) != null
                    it.copy(
                        // **登录成功 ≠ 这次一定拉到了数据**。教务刚登录完就赶上网络抖动时，
                        // 旧写法 `anySuccess || hasSnapshot` 会把人送回登录门 —— 用户刚从
                        // 登录页回来，又要再输一次密码。cookie 还在就说明登录是成功的，
                        // 这时该给错误页（可重试），而不是把登录门再推到他脸上。
                        phase = when {
                            anySuccess || hasCache -> Phase.Ready
                            jwAuthFailed || !store.session.loggedIn -> Phase.NeedLogin
                            else -> Phase.Failed
                        },
                        snapshot = snapshot ?: it.snapshot,
                        refreshing = false,
                        error = if (anyFailure) detail.ifBlank { reason } else null,
                        // 只读 = 「没有可用登录态」或「这次没刷到，数据不是实时」；
                        // 有缓存才有得看，没缓存时只读没有意义。
                        readOnly = hasCache && (jwFailed || !store.session.loggedIn),
                        everExpired = when {
                            anySuccess -> false
                            jwAuthFailed -> true
                            else -> it.everExpired
                        },
                        lastSyncAt = if (anySuccess) System.currentTimeMillis() else it.lastSyncAt,
                        weekIndex = if (snapshot != null) weekIndexOfToday(snapshot) else it.weekIndex,
                        refreshMark = when {
                            silent -> it.refreshMark
                            anyFailure -> RefreshMark.Warn
                            else -> RefreshMark.Ok
                        },
                        refreshReason = if (silent) it.refreshReason else reason.ifBlank { null },
                        // 一卡通失效/成功状态**当场落地**，不用等用户进设置再点一次刷新
                        card = when {
                            cardAuthFailed -> it.card.copy(
                                bound = false,
                                canRecharge = false,
                                payRequest = 0L,
                                payUrl = "",
                                busy = false,
                                error = cardResult.exceptionOrNull()?.message?.takeIf { m -> m.isNotBlank() }
                                    ?: "登录已失效，请到设置里重新登录",
                            )
                            cardOk -> cardManager.loadCard(it.card)
                            else -> it.card
                        },
                        ssoAuto = CampusCardManager.readSsoAuto(store),
                    )
                }
                // 教务 cookie 被服务端判掉：存过密码就静默重登一次，
                // 成功后会自己再跑一遍刷新，把这次该拿的数据补回来。
                if (jwAuthFailed && store.session.secrets.has(SecretStore.Scope.Edu)) {
                    eduAuthManager.retryWithAuto(report = !silent)
                }
                // 电费与校园卡同源（统一身份认证）：这次带上了卡这一侧，就顺手把电费也续上
                if (withCard && (store.session.zhydBound || store.session.cardEverBound)) cardManager.fetchPower()
                // 校园卡会话失效不自动重登：状态里已经提示去设置手动登录
                if (!silent) clearMarkLater()
                // 任一方刷成功都上传：云端永远是最新一份
                if (anySuccess) {
                    runCatching { KeepAliveScheduler.sync(store.appContext, store) }
                    uploadIfConfigured()
                }
                // 两个已登录账户都失败（或压根没登录）→ WebDAV 兜底，至少能看到数据
                if (!anySuccess) davManager.fetchFallback(cardManager::loadCard)
            } finally {
                refreshGuard.set(false)
            }
        }
    }

    /** 从磁盘把偏好全量还原进 [UiState]，WebDAV 导入/兜底复用同一份逻辑。 */
    private fun applyStoredPrefs(current: UiState): UiState = current.copy(
        dark = loadThemeMode().let { themeDark(it) },
        themeMode = ThemeMode.of(store.preference.themeMode),
        fontScale = FontScale.of(store.preference.fontScale),
        dockStyle = DockStyle.of(store.preference.dockStyle),
        uiStyle = UiStyle.of(store.preference.uiStyle),
        dynamicColor = store.preference.dynamicColor,
        seedColor = SeedPreset.of(store.preference.seedColor).id,
        amoled = store.preference.amoled,
        scheduleViewMode = if (store.preference.scheduleViewMode == "day") "day" else "week",
        hideEmptyWeekend = store.preference.hideEmptyWeekend,
        scheduleDays = store.preference.scheduleDays,
        haptics = store.preference.haptics,
        nameMode = NameMode.of(store.preference.nameMode),
        nickname = store.preference.nickname,
        nav = NavLayout.parse(store.preference.navOrder, store.preference.navHidden),
        overview = OverviewLayout.parse(store.preference.overviewOrder, store.preference.overviewHidden),
    )

    /** 标记停留 1.8~4 秒后回到普通图标。 */
    private fun clearMarkLater() {
        // 上一次的收尾还在等，就先取消：连续两次刷新时，先启动的那个协程
        // 会在 2 秒后把后一次刚点亮的标记清掉，看着像「第二次点击没生效」。
        clearMarkJob?.cancel()
        clearMarkJob = viewModelScope.launch {
            // 对号只需要证明「回来了」，1.8 秒足够；带原因的提示要读完那句话，给 4 秒。
            val hold = when (_state.value.refreshMark) {
                RefreshMark.Warn, RefreshMark.Notice -> 4_000L
                else -> 1_800L
            }
            delay(hold)
            _state.update {
                it.copy(refreshMark = RefreshMark.None, refreshReason = null)
            }
        }
    }


    open fun dismissToast(message: String?) =
        _state.update { if (it.toast == message) it.copy(toast = null) else it }

    companion object {
        /** 卡片余额多久算「旧」：超过就顺手在启动时拉一次。 */
        private const val CARD_STALE_MS = 3 * 60 * 60 * 1000L

        fun factory(store: Store, systemDark: Boolean = false) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                TaskViewModel(store, systemDark) as T
        }

        fun weekIndexOfToday(snapshot: Snapshot?): Int {
            val data = snapshot?.data ?: return 0
            if (data.weeks.isEmpty()) return 0
            val byCurrent = data.weeks.indexOfFirst { it.no == data.currentWeek }
            if (byCurrent >= 0) return byCurrent
            val today = LocalDate.now().toString()
            val byDate = data.weeks.indexOfFirst { week -> week.days.any { it.date == today } }
            return if (byDate >= 0) byDate else 0
        }
    }
}
