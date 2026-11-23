package com.luolit.app.ui

import android.webkit.CookieManager

import com.luolit.app.ui.theme.FontScale

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.data.ApiException
import com.luolit.app.data.CardApi
import com.luolit.app.data.CardService
import com.luolit.app.data.CasAuth
import com.luolit.app.data.DataService
import com.luolit.app.data.Exam
import com.luolit.app.data.ImportPlan
import com.luolit.app.data.JwAuth
import com.luolit.app.data.ManualExam
import com.luolit.app.data.SecretStore
import com.luolit.app.data.Snapshot
import com.luolit.app.data.Store
import com.luolit.app.data.DavConfig
import com.luolit.app.data.SyncBundle
import com.luolit.app.data.SyncCard
import com.luolit.app.data.SyncMerge
import com.luolit.app.data.SyncPrefs
import com.luolit.app.data.UpdateChecker
import com.luolit.app.data.UpdateInfo
import com.luolit.app.data.WebDav
import com.luolit.app.data.WebDavClient
import com.luolit.app.data.ZhydService
import com.luolit.app.data.ZhydWebSession
import com.luolit.app.data.compareVersions
import com.luolit.app.login.WebSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean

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
    /**
     * 是否保存了自动登录凭证。
     *
     * 凭证是**校园卡与教务共用**的一对统一身份认证账号密码，所以解绑校园卡
     * 不会影响教务那边的自动登录（界面上也写明了这条）。
     */
    val auto: Boolean = false,
    /** 正在验证账号密码 / 静默自动登录中。 */
    val autoBusy: Boolean = false,
    /** 自动登录设置区的错误（账号密码错、滑块没过等），不影响手动绑定。 */
    val autoError: String? = null,
    /**
     * 统一身份认证走到第二步：需要用户手动填企业微信动态码。
     *
     * 只在用户在场的手动/保存流程里出现；后台静默重登遇到它直接失败，
     * 不会把界面挂住等人。
     */
    val autoCode: Boolean = false,
    val autoCodeHint: String = "",
    /** 「该打开绑定页了」的计数器，用法同 [UiState.loginRequest]。 */
    val bindRequest: Long = 0L,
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
            fontScale = FontScale.of(store.fontScale),
            dockStyle = DockStyle.of(store.dockStyle),
            haptics = store.haptics,
            eduRefresh = AutoRefreshUi(
                enabled = store.autoEduRefreshOn,
                minutes = store.autoEduRefreshMinutes,
                at = store.autoEduRefreshAt,
            ),
            cardRefresh = AutoRefreshUi(
                enabled = store.autoCardRefreshOn,
                minutes = store.autoCardRefreshMinutes,
                at = store.autoCardRefreshAt,
            ),
            nameMode = NameMode.of(store.nameMode),
            nickname = store.nickname,
            nav = NavLayout.parse(store.navOrder, store.navHidden),
            overview = OverviewLayout.parse(store.overviewOrder, store.overviewHidden),
            manualExams = store.readManualExams(),
            card = loadCard(),
            power = loadPower(),
            eduAuto = EduAutoUi(enabled = store.secrets.has(SecretStore.Scope.Edu)),
            dav = loadDav(),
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

    /** 教务的静默重登也只跑一份，避免刷新和定时任务同时打登录接口。 */
    private var eduAutoJob: Job? = null

    /** 统一身份认证第二步：等用户填动态码。 */
    private var autoCodeDeferred: CompletableDeferred<String?>? = null

    init {
        // 被隐藏的页面不能当启动页：上次若把「概览」藏了，这里落到第一个可见页
        val nav = _state.value.nav
        if (!nav.isVisible(_route.value)) nav.visible.firstOrNull()?.let { _route.value = it }
        restore()
        // 定时刷新只在进程活着时跑：没有 WorkManager，进程没了就停。
        // 重启后第一次检查会拿开关记录的时间和系统时间比较，补上错过的那次。
        viewModelScope.launch {
            delay(5_000)
            while (true) {
                checkAutoRefresh()
                delay(60_000)
            }
        }
    }

    fun restore() {
        val snapshot = store.readSnapshot()
        val loggedIn = store.loggedIn
        // 失效标记与缓存一起判断：失效过但没缓存（比如清过数据）等于从没登录过
        val expired = store.sessionExpired && snapshot != null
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
        if (!willRefresh && expired && store.secrets.has(SecretStore.Scope.Edu)) retryJwWithAuto()
        // 校园卡：绑过就顺手更新一次，但只在放了大半天没更新时才拉 ——
        // 每次启动都请求一次，就为了看一眼余额，没必要。
        // 已经在 refresh 里一起刷过时不要再来一次：两个请求打的是同一个页面。
        if (!willRefresh && store.cardBound && System.currentTimeMillis() - store.cardAt > CARD_STALE_MS) refreshCard()
        // 电费同理：有电费会话就刷新它；从没取过但绑过统一身份时也试一次
        // （第一次拿不到会话会写回错误，不会把校园卡判失效）
        if (!willRefresh &&
            System.currentTimeMillis() - store.powerAt > CARD_STALE_MS &&
            (store.zhydBound || store.cardEverBound)
        ) {
            fetchPower()
        }

        // 统一身份不做开机静默重登：失效后由用户去设置里手动登录。
        // 新装的机器 / 清过数据的机器：本地没快照但配过网盘，自动拉一次。

        // 只在「确实什么都没有」时触发——有本地数据时自动下载会静默覆盖用户界面设置。
        if (snapshot == null && _state.value.dav.autoDownload && _state.value.dav.configured) {
            davDownload()
        }
    }

    /** 从磁盘读出 WebDAV 配置（不含解密，密码只体现为 hasPassword）。 */
    private fun loadDav(): DavUi = DavUi(
        server = store.davServer,
        directory = store.davDirectory,
        user = store.davUser,
        file = store.davFile.ifBlank { WebDav.DEFAULT_REMOTE_FILE },
        hasPassword = store.davHasPassword,
        autoUpload = store.davAutoUpload,
        autoDownload = store.davAutoDownload,
        lastAt = store.davLastSyncAt,
    )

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

    // ------------------------------------------------------------------ WebDAV 同步

    /**
     * 一次同步动作的结果：要么是一次状态补丁，要么是一句错误提示。
     *
     * 用一个窄接口而不是抛异常表达「失败但不算异常的情况」（配置没填完、云端没文件）：
     * 那些不是 bug，界面要显示成普通的说明文字而不是红色的错误。
     */
    private sealed interface DavOutcome {
        data class Patch(val apply: (DavUi) -> DavUi) : DavOutcome
        data class Fail(val message: String) : DavOutcome
    }

    private fun ok(patch: (DavUi) -> DavUi): DavOutcome = DavOutcome.Patch(patch)
    private fun fail(message: String): DavOutcome = DavOutcome.Fail(message)

    /**
     * 组装一次同步要用的连接参数。
     *
     * 密码在 IO 线程读：它要过一遍 Keystore 解密，首次还会触发一次 KeyGenerator，
     * 放在主线程上会让「点同步」的那一下明显卡顿。
     */
    private suspend fun davConfig(): DavConfig = withContext(Dispatchers.IO) {
        DavConfig(
            server = store.davServer,
            directory = store.davDirectory,
            user = store.davUser,
            password = store.davPassword,
            file = store.davFile.ifBlank { WebDav.DEFAULT_REMOTE_FILE },
        )
    }

    /**
     * 执行一次同步动作，统一维护 [DavUi.busy] 与 [DavUi.message]。
     *
     * 三个入口（测试连接、上传、下载）的收尾长得一样，抽出来是为了让「失败时 busy
     * 一定要被清掉」只有一处 —— 忘了清的后果是按钮永远转圈，只能杀进程。
     */
    private fun launchDav(label: String, block: suspend () -> DavOutcome) {
        if (_state.value.dav.busy) return
        _state.update { it.copy(dav = it.dav.copy(busy = true, busyLabel = label, message = null)) }
        viewModelScope.launch {
            val outcome = try {
                block()
            } catch (e: ApiException) {
                fail(e.message ?: "同步失败")
            } catch (e: Exception) {
                fail(e.message ?: "同步失败")
            }
            _state.update { current ->
                current.copy(
                    dav = when (outcome) {
                        is DavOutcome.Patch -> outcome.apply(current.dav).copy(busy = false, busyLabel = "")
                        is DavOutcome.Fail -> current.dav.copy(
                            busy = false,
                            busyLabel = "",
                            message = outcome.message,
                            messageOk = false,
                        )
                    },
                )
            }
        }
    }

    /** 一键套用网盘预设（目前只有坚果云）。 */
    fun applyDavPreset(preset: DavPreset) {
        store.davServer = preset.server
        store.davDirectory = preset.directory
        _state.update {
            it.copy(dav = it.dav.copy(server = preset.server, directory = preset.directory, tested = null))
        }
    }

    /** 改服务器地址。只改存储、不立即联网；下次「测试连接」才验证。 */
    open fun setDavServer(value: String) {
        store.davServer = value
        _state.update { it.copy(dav = it.dav.copy(server = value, tested = null)) }
    }

    /** 远程目录。允许 `dav/luolit` 这种少前导斜杠的写法，拼接时由 [WebDav.remotePath] 补。 */
    open fun setDavDirectory(value: String) {
        store.davDirectory = value
        _state.update { it.copy(dav = it.dav.copy(directory = value, tested = null)) }
    }

    open fun setDavUser(value: String) {
        store.davUser = value
        _state.update { it.copy(dav = it.dav.copy(user = value, tested = null)) }
    }

    open fun setDavFile(value: String) {
        val file = value.trim().ifBlank { WebDav.DEFAULT_REMOTE_FILE }
        store.davFile = file
        _state.update { it.copy(dav = it.dav.copy(file = file)) }
    }

    /** 写应用密码。传空串 = 清除。密码只以「有没有」的形式进状态，从不回显明文。 */
    fun setDavPassword(value: String) {
        store.davPassword = value
        _state.update { it.copy(dav = it.dav.copy(hasPassword = store.davHasPassword, tested = null)) }
    }

    open fun setDavAutoUpload(on: Boolean) {
        store.davAutoUpload = on
        touchPrefs()
        _state.update { it.copy(dav = it.dav.copy(autoUpload = on)) }
    }

    open fun setDavAutoDownload(on: Boolean) {
        store.davAutoDownload = on
        touchPrefs()
        _state.update { it.copy(dav = it.dav.copy(autoDownload = on)) }
    }

    /**
     * 未登录时有人的唯一出路：进「从网盘恢复」配置页。
     *
     * 这条路径存在的理由很具体 —— 换设备 / 重装后，本机没有 cookie 也没有快照，
     * 而同步来的数据**本来就不含凭据**，所以完全可以先取回数据、之后（或者一直不）
     * 再登录教务。之前同步入口只放在「设置 → 同步」里，而设置页只有登录后才能进，
     * 新用户等于永远走不到那一步。
     */
    fun requestDavImport() {
        _state.update { it.copy(phase = Phase.DavSetup, dav = it.dav.copy(message = null)) }
    }

    /** 从「从网盘恢复」退回首屏。 */
    fun cancelDavImport() {
        _state.update {
            it.copy(phase = if (it.snapshot != null) Phase.Ready else Phase.NeedLogin)
        }
    }

    /** 用当前填的配置探活。 */
    fun testDav() = launchDav("正在连接…") {
        val config = davConfig()
        config.problem()?.let { return@launchDav fail(it) }
        // probe：建目录 → 写一个探活文件 → 删掉 → 读元数据。
        // 不能用「GET 一次目录」来判断连通性：坚果云对 /dav/ 目录本身回 403
        // OperationNotAllowed，看起来和「账号被拒」一模一样，实测踩过。
        val meta = WebDavClient(config).probe()
        ok {
            it.copy(
                tested = true,
                message = if (meta.exists) {
                    "连接成功，云端已有同步文件（${meta.length} 字节）"
                } else {
                    "连接成功，目录可写；云端还没有同步文件"
                },
                messageOk = true,
            )
        }
    }

    /**
     * 刷新成功后按开关决定要不要把本机数据推上云。
     *
     * 调用点是 [refresh]（下拉刷新 / 启动与登录后的自动刷新）与 [fetchCard]（一卡通单独刷新），
     * 也就是**设置里那个「刷新后自动上传」管的是这两个入口**，与用户从哪个页面点刷新无关。
     *
     * 旧实现漏了开关本身：只判断「配没配网盘」，于是用户把开关关掉，每次刷新照样上传 ——
     * 开关看着有、实际没接线。现在关掉后只有「上传本机」按钮会传。
     *
     * [launchDav] 内部有 `dav.busy` 防重入，并发触发不会重复上传。
     */
    private fun uploadIfConfigured() {
        if (!store.davAutoUpload) return
        if (_state.value.dav.configured) davUpload()
    }

    /**
     * 把本机数据打包上传。
     *
     * 打包内容见 [SyncBundle]：**不含任何登录凭据**，所以只读态（cookie 失效）也能上传
     * —— 上传的是本地快照，用不着教务账号。
     */
    fun davUpload() = launchDav("正在上传…") {
        val config = davConfig()
        config.problem()?.let { return@launchDav fail(it) }
        val bundle = withContext(Dispatchers.IO) {
            SyncBundle(
                at = System.currentTimeMillis(),
                from = android.os.Build.MODEL.orEmpty(),
                dataAt = store.dataAt,
                prefAt = store.prefAt,
                snapshot = store.readSnapshot(),
                manualExams = store.readManualExams(),
                card = store.exportCard().takeIf { it.name.isNotBlank() || it.balance.isNotBlank() },
                prefs = store.exportPrefs(),
            )
        }
        if (!bundle.hasData && bundle.prefs.isEmpty) {
            return@launchDav fail("本机还没有可同步的数据，先刷新一次教务")
        }
        withContext(Dispatchers.IO) { WebDavClient(config).upload(SyncBundle.encode(bundle)) }
        val at = System.currentTimeMillis()
        withContext(Dispatchers.IO) { store.davLastSyncAt = at }
        ok {
            it.copy(
                tested = true,
                lastAt = at,
                message = "已上传 · ${bundleSummary(bundle)}",
                messageOk = true,
            )
        }
    }

    /**
     * 从网盘下载，并**先放进待确认状态**，不直接覆盖。
     *
     * 下载和导入分成两步：下载只是把文件读回来，导入会换掉本地数据与偏好。中间隔着
     * 一次确认，用户才能在「云端比本机旧三天」这种情况下说不。
     */
    fun davDownload() = launchDav("正在下载…") {
        val config = davConfig()
        config.problem()?.let { return@launchDav fail(it) }
        val file = withContext(Dispatchers.IO) { WebDavClient(config).download() }
            ?: return@launchDav fail("云端还没有同步文件，先在这台设备上传一次")
        val bundle = SyncBundle.decode(file.body)
            ?: return@launchDav fail("云端文件不是洛理Lite的同步包")
        val plan = withContext(Dispatchers.IO) {
            SyncMerge.plan(
                remote = bundle,
                localDataAt = store.dataAt,
                localHasSnapshot = store.readSnapshot() != null,
                localPrefs = store.exportPrefs(),
            )
        }
        ok {
            it.copy(
                tested = true,
                pendingImport = plan,
                message = if (plan.conflicts) "云端有可导入的数据，确认后生效" else "已准备好导入",
                messageOk = true,
            )
        }
    }
    open fun davConfirmImport() {
        val plan = _state.value.dav.pendingImport ?: return
        val bundle = plan.bundle

        // 1) 先落盘。快照：写进去之前先确认写得进去，失败就保留本机原数据，
        //    绝不让「导入」把一份坏缓存盖到好的上面。
        val snapshotOk = bundle.snapshot != null && runCatching { store.writeSnapshot(bundle.snapshot) }.isSuccess
        val manual = bundle.manualExams.filter { it.manual }
        // 考试信息也属于同步内容：显式导入时以云端那份为准，包含「一台设备删掉了」的情况
        store.writeManualExams(manual)
        bundle.card?.let { store.importCard(it) }
        store.importPrefs(bundle.prefs)
        val at = System.currentTimeMillis()
        store.davLastSyncAt = at

        // 2) 再把磁盘状态读回内存。偏好散在 UiState 好几个字段里，逐字段猜很容易漏，
        //    这里统一走与启动时相同的读取路径。
        val restored = if (snapshotOk) store.readSnapshot() else _state.value.snapshot
        val card = loadCard()
        val dark = loadThemeMode().let { themeDark(it) }
        val themeMode = ThemeMode.of(store.themeMode)
        val fontScale = FontScale.of(store.fontScale)
        val dockStyle = DockStyle.of(store.dockStyle)
        val haptics = store.haptics
        val nameMode = NameMode.of(store.nameMode)
        val nickname = store.nickname
        val nav = NavLayout.parse(store.navOrder, store.navHidden)
        val overview = OverviewLayout.parse(store.overviewOrder, store.overviewHidden)
        val weekIndex = if (restored != null) weekIndexOfToday(restored) else _state.value.weekIndex

        _state.update { current ->
            // 登录门或「从网盘恢复」页进来的都算「原本进不去」：导入成功后要放行到只读浏览
            val wasBlocked = current.phase == Phase.NeedLogin || current.phase == Phase.DavSetup
            current.copy(
                snapshot = restored,
                manualExams = manual,
                card = card,
                dark = dark,
                themeMode = themeMode,
                fontScale = fontScale,
                dockStyle = dockStyle,
                haptics = haptics,
                nameMode = nameMode,
                nickname = nickname,
                nav = nav,
                overview = overview,
                weekIndex = weekIndex,
                // 从来没登录过的人导入了数据：直接进只读浏览，不把他挡在登录门上
                phase = if (wasBlocked && restored != null) Phase.Ready else current.phase,
                readOnly = if (wasBlocked && restored != null) true else current.readOnly,
                lastSyncAt = store.dataAt,
                dav = current.dav.copy(
                    pendingImport = null,
                    busy = false,
                    busyLabel = "",
                    lastAt = at,
                    message = when {
                        bundle.snapshot != null && !snapshotOk -> "快照写入失败，已保留本机原数据"
                        else -> "已导入 · ${bundleSummary(bundle)}"
                    },
                    messageOk = true,
                ),
            )
        }
        // 导入的页面排布可能把当前页藏起来了：路由必须落到一个可见页上
        if (!_state.value.nav.isVisible(_route.value)) {
            _state.value.nav.visible.firstOrNull()?.let { _route.value = it }
        }
    }
    /**
     * 测试入口：直接放入一份「已下载、待确认」的同步包。
     *
     * 真实路径要联网（`davDownload`），而这里要验的是**确认之后的落点**
     * （新用户导入完是进只读浏览，还是被推回登录门），与网络无关。
     */
    internal var pendingImportForTest: SyncBundle?
        get() = _state.value.dav.pendingImport?.bundle
        set(value) {
            if (value == null) {
                _state.update { it.copy(dav = it.dav.copy(pendingImport = null)) }
                return
            }
            val plan = com.luolit.app.data.SyncMerge.plan(
                remote = value,
                localDataAt = store.dataAt,
                localHasSnapshot = store.readSnapshot() != null,
                localPrefs = store.exportPrefs(),
            )
            _state.update { it.copy(dav = it.dav.copy(pendingImport = plan)) }
        }

    open fun davCancelImport() = _state.update {
        it.copy(dav = it.dav.copy(pendingImport = null, message = "已取消导入，本机数据未改动", messageOk = true))
    }

    open fun dismissDavMessage() = _state.update { it.copy(dav = it.dav.copy(message = null)) }

    /** 同步包里有什么，用一句人话说清楚（上传/导入成功后显示）。 */
    private fun bundleSummary(bundle: SyncBundle): String {
        val bits = buildList {
            if (bundle.snapshot != null) add("课表与成绩")
            if (bundle.manualExams.isNotEmpty()) add("${bundle.manualExams.size} 场手动考试")
            if (bundle.card != null) add("校园卡余额")
            if (!bundle.prefs.isEmpty) add("外观与页面设置")
        }
        return if (bits.isEmpty()) "没有内容" else bits.joinToString(" · ")
    }

    // ------------------------------------------------------------------ 校园卡

    /** 从存储里恢复卡片状态；余额数字和 cookie 的生命周期不一致，各读各的。 */
    private fun loadCard(): CardUi = CardUi(
        bound = store.cardBound,
        // 登录态失效后 cookie 会被清掉，但**上次读到的余额留着**：
        // 一个明确标了「上次更新于…」的旧数字，比一片空白有用
        balance = store.cardBalance,
        name = store.cardName,
        cardNo = store.cardNo,
        department = store.cardDept,
        validUntil = store.cardValid,
        at = store.cardAt,
        auto = store.secrets.has(SecretStore.Scope.Sso),
    )

    /** 从存储里恢复电费状态。会话与数字分开读，理由同 [loadCard]。 */
    private fun loadPower(): PowerUi = PowerUi(
        building = store.powerBuilding,
        room = store.powerRoom,
        kwh = store.powerKwh,
        money = store.powerMoney,
        subsidy = store.powerSubsidy,
        subsidyMoney = store.powerSubsidyMoney,
        at = store.powerAt,
    )

    /**
     * 请求绑定：只把计数器 +1，由外壳去拉起 [com.luolit.app.login.CardLoginActivity]。
     *
     * 页面不该自己持有 ActivityResultLauncher —— 概览和设置两处入口都要绑定，
     * 各写一份就会有两套结果处理。
     */
    open fun requestCardBind() = _state.update {
        it.copy(card = it.card.copy(error = null, bindRequest = it.card.bindRequest + 1))
    }

    /** 绑定页回来了。null = 用户取消，什么都不做。 */
    open fun onCardCookie(cookie: String?) {
        if (!CardApi.hasSession(cookie)) return
        store.cardCookie = cookie!!
        store.cardEverBound = true
        _state.update { it.copy(card = it.card.copy(bound = true, busy = true, error = null)) }
        fetchCard()
        // 刚登录统一身份，CAS 会话是新的：顺手把电费会话也换一次
        fetchPower()
    }

    /** 概览卡片上的刷新角标 / 设置页的「刷新余额」。 */
    open fun refreshCard() {
        // 没有会话就直接开登录页：统一身份**不做静默重登**，
        // 因为它的登录可能触发企业微信动态码，自动尝试会打扰用户。
        if (!store.cardBound) {
            requestCardBind()
            return
        }
        if (_state.value.card.busy) return
        _state.update { it.copy(card = it.card.copy(busy = true, error = null)) }
        fetchCard()
    }

    /**
     * 设置页保存自动登录：**先真登一次再落盘**。
     *
     * 不能只把密码存起来就算数 —— 密码错 / 滑块过不去 / 教务改版，都要在用户
     * 还在设置页的时候告诉他，而不是等到下次开屏静默失败。
     */
    open fun saveCardAuto(account: String, password: String) {
        val user = account.trim()
        if (user.isEmpty() || password.isEmpty()) {
            _state.update { it.copy(card = it.card.copy(autoError = "学号和密码都要填")) }
            return
        }
        if (_state.value.card.autoBusy) return
        _state.update {
            it.copy(card = it.card.copy(autoBusy = true, autoError = null, error = null))
        }
        viewModelScope.launch {
            try {
                val session = withContext(Dispatchers.IO) {
                    CasAuth.login(
                        account = user,
                        password = password,
                        fingerprint = store.casFingerprint,
                        requestCode = ::requestAutoCode,
                    )
                }
                val saved = withContext(Dispatchers.IO) {
                    store.secrets.remember(SecretStore.Scope.Sso, user, password)
                }
                withContext(Dispatchers.IO) {
                    store.cardCookie = session.cookie
                    store.cardEverBound = true
                }
                _state.update {
                    it.copy(
                        card = it.card.copy(
                            bound = true,
                            busy = true,
                            auto = saved,
                            autoBusy = false,
                            autoError = if (saved) null else "登录成功，但这台机器存不了密码",
                            error = null,
                        ),
                        toast = if (saved) "已开启自动登录" else null,
                    )
                }
                fetchCard()
                // 自动登录成功也意味着 CAS 会话是新的，电费一起续上
                fetchPower()
            } catch (e: Exception) {
                val message = (e as? ApiException)?.message
                    ?: e.message
                    ?: "自动登录没成功"
                _state.update {
                    it.copy(card = it.card.copy(autoBusy = false, autoError = message))
                }
            }
        }
    }

    /** 关闭自动登录：删掉本机密码。已经拿到的校园卡会话和余额保留。 */
    open fun disableCardAuto() {
        viewModelScope.launch(Dispatchers.IO) { store.secrets.forget(SecretStore.Scope.Sso) }
        _state.update {
            it.copy(
                card = it.card.copy(auto = false, autoError = null),
                toast = "已关闭自动登录",
            )
        }
    }

    /* ---------------- 统一身份认证：企业微信动态码 ---------------- */

    /**
     * 等用户手动填企业微信动态码。
     *
     * 超时（3 分钟）或用户取消都返回 null；调用方据此中止整次登录，
     * 不会留下半个会话，也不会一直占着 IO 线程。
     */
    private suspend fun requestAutoCode(hint: String): String? {
        val deferred = CompletableDeferred<String?>()
        autoCodeDeferred = deferred
        _state.update {
            it.copy(card = it.card.copy(autoCode = true, autoCodeHint = hint, autoError = null))
        }
        val code = withTimeoutOrNull(CODE_TIMEOUT_MS) { deferred.await() }
        autoCodeDeferred = null
        _state.update {
            it.copy(card = it.card.copy(autoCode = false, autoCodeHint = ""))
        }
        return code?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** 账户管理页里填完动态码后调用。 */
    open fun submitCardAutoCode(code: String) {
        autoCodeDeferred?.complete(code.trim())
    }

    open fun cancelCardAutoCode() {
        autoCodeDeferred?.complete(null)
    }

    /* ---------------- 教务自动登录 ---------------- */

    /**
     * 保存教务自动登录：**先真登录一次再落盘**。
     *
     * 教务的验证码是 4 位图片字符（不是动态码），由 [JwAuth] 在后台走 OCR；
     * 成功顺便拿到会话，直接进入已登录状态；失败不留下任何凭证。
     */
    open fun saveEduAuto(account: String, password: String) {
        val user = account.trim()
        if (user.isEmpty() || password.isEmpty()) {
            _state.update { it.copy(eduAuto = it.eduAuto.copy(error = "学号和密码都要填")) }
            return
        }
        if (_state.value.eduAuto.busy) return
        _state.update { it.copy(eduAuto = it.eduAuto.copy(busy = true, error = null)) }
        viewModelScope.launch {
            try {
                val session = withContext(Dispatchers.IO) {
                    JwAuth.login(store.appContext, user, password)
                }
                val saved = withContext(Dispatchers.IO) {
                    store.secrets.remember(SecretStore.Scope.Edu, user, password)
                }
                if (!saved) {
                    _state.update {
                        it.copy(
                            eduAuto = it.eduAuto.copy(
                                busy = false,
                                error = "登录成功，但这台机器存不了密码",
                            ),
                        )
                    }
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    store.cookie = session.cookie
                    store.sessionExpired = false
                    store.clearData()
                }
                sessionGeneration++
                _state.update {
                    it.copy(
                        phase = Phase.Loading,
                        snapshot = null,
                        readOnly = false,
                        everExpired = false,
                        eduAuto = it.eduAuto.copy(enabled = true, busy = false, error = null),
                        toast = "教务自动登录已开启",
                    )
                }
                refresh(silent = true)
            } catch (e: Exception) {
                val message = (e as? ApiException)?.message ?: e.message ?: "教务自动登录没成功"
                _state.update {
                    it.copy(eduAuto = it.eduAuto.copy(busy = false, error = message))
                }
            }
        }
    }

    /** 关闭教务自动登录：删掉凭证，不动当前已经登录的会话。 */
    open fun disableEduAuto() {
        viewModelScope.launch(Dispatchers.IO) { store.secrets.forget(SecretStore.Scope.Edu) }
        _state.update {
            it.copy(
                eduAuto = it.eduAuto.copy(enabled = false, error = null),
                toast = "已关闭教务自动登录",
            )
        }
    }

    /**
     * 静默自动登录：只用于「存过密码但没有会话」的场景。
     *
     * 失败不弹窗；把原因写进 [CardUi.autoError]，用户进设置能看到。
     */
    /**
     * 刷新前给教务补一次静默登录：只针对「本该登录、但现在没有会话」的账户。
     *
     * 教务登录只有 OCR 验证码，没有手机动态码，静默重登不会打扰用户。
     * **统一身份不在这里重登**：它的登录可能触发企业微信动态码，自动尝试会让手机
     * 反复收到验证码；统一身份失效后一律由用户去设置里手动登录。
     */
    private suspend fun autoLoginMissing() {
        val credsEdu = if (store.cookie.isBlank() && store.sessionExpired) {
            withContext(Dispatchers.IO) { store.secrets.load(SecretStore.Scope.Edu) }
        } else null
        if (credsEdu != null) {
            try {
                val session = withContext(Dispatchers.IO) {
                    JwAuth.login(store.appContext, credsEdu.account, credsEdu.password)
                }
                withContext(Dispatchers.IO) {
                    store.cookie = session.cookie
                    store.sessionExpired = false
                }
                _state.update { it.copy(eduAuto = it.eduAuto.copy(error = null)) }
            } catch (e: Exception) {
                val message = (e as? ApiException)?.message ?: "教务自动登录失败"
                _state.update { it.copy(eduAuto = it.eduAuto.copy(error = message)) }
            }
        }
    }

    /**
     * 教务 cookie 被服务端判失效后的自动重登。
     *
     * 登录成功后重新跑一次刷新，让这次下拉真的把数据带回来，而不是只换了个 cookie。
     */
    private fun retryJwWithAuto(report: Boolean = false) {
        if (eduAutoJob?.isActive == true) return
        eduAutoJob = viewModelScope.launch {
            val creds = withContext(Dispatchers.IO) { store.secrets.load(SecretStore.Scope.Edu) } ?: return@launch
            try {
                val session = withContext(Dispatchers.IO) {
                    JwAuth.login(store.appContext, creds.account, creds.password)
                }
                withContext(Dispatchers.IO) {
                    store.cookie = session.cookie
                    store.sessionExpired = false
                }
                _state.update { it.copy(eduAuto = it.eduAuto.copy(error = null)) }
                // 等这一次 refresh 的 finally 把互斥锁放掉
                delay(80)
                // 手动下拉触发的自动重登：补跑的那次也按手动刷新反馈，
                // 否则用户看到的还是上一条「登录已失效」，以为没修好
                refresh(silent = !report)
            } catch (e: Exception) {
                val message = (e as? ApiException)?.message ?: "教务自动登录失败"
                _state.update { it.copy(eduAuto = it.eduAuto.copy(error = message)) }
            }
        }
    }

    /*
     * 统一身份**不做静默重登**。
     *
     * 它的登录流程可能触发企业微信动态码 —— 每次自动尝试都可能让手机收到一条验证码。
     * 因此会话失效后只把状态写成「登录已失效，请到设置里重新登录」，
     * 真正登录由用户在账户管理页手动完成（那里能输入动态码）。
     */

    private fun failCardAuth() {
        store.cardCookie = ""
        _state.update {
            it.copy(
                card = it.card.copy(
                    bound = false,
                    busy = false,
                    auto = store.secrets.has(SecretStore.Scope.Sso),
                    error = "登录已失效，请到设置里重新登录",
                ),
            )
        }
    }

    private fun fetchCard() {
        val cookie = store.cardCookie
        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { CardService.fetch(cookie) }
                withContext(Dispatchers.IO) {
                    store.cardBalance = info.balance
                    store.cardName = info.name
                    store.cardNo = info.cardNo
                    store.cardDept = info.department
                    store.cardValid = info.validUntil
                    store.cardAt = System.currentTimeMillis()
                }
                _state.update {
                    it.copy(
                        card = it.card.copy(
                            bound = true,
                            balance = info.balance,
                            name = info.name,
                            cardNo = info.cardNo,
                            department = info.department,
                            validUntil = info.validUntil,
                            at = store.cardAt,
                            busy = false,
                            error = null,
                        ),
                    )
                }
                // **一卡通登录/刷新成功也要更新 WebDAV**：
                // 「任何一个账户登录成功」都该把最新余额推到云端，不能只有教务刷新才传。
                uploadIfConfigured()
            } catch (e: ApiException) {
                if (e.auth) {
                    // 统一身份会话失效：不自动重登（可能触发企业微信动态码），
                    // 交给用户去设置里手动登录
                    failCardAuth()
                } else {
                    _state.update {
                        it.copy(card = it.card.copy(busy = false, error = e.message ?: "读取余额失败"))
                    }
                }
            }
        }
    }

    /**
     * 拉一次寝室电费。
     *
     * 先用存下来的电费会话；失效了再拿统一身份认证的 CAS 会话换一张 ticket。
     * **不做静默账号登录**（会触发企业微信动态码），CAS 会话也没有时只把状态写成
     * 「需重新登录」，不碰校园卡那一块。
     */
    private fun fetchPower() {
        if (_state.value.power.busy) return
        val saved = store.zhydCookie
        // CookieManager 是 WebView 的罐子：读操作留在主线程，读不到当成没有。
        // 两个路径都要照顾：
        //   ids 的 TGC / JSESSIONID 种在 `/authserver`，问根路径拿不到；
        //   电费的 JSESSIONID 种在 `/zhyd`，同样不能被根路径过滤掉。
        val idsCookie = runCatching {
            CookieManager.getInstance().getCookie("http://${ZhydService.CAS_HOST}/authserver/")
        }.getOrNull().orEmpty()
        val webPowerCookie = runCatching {
            CookieManager.getInstance().getCookie("http://${ZhydService.HOST}/zhyd/")
        }.getOrNull().orEmpty()
        _state.update { it.copy(power = it.power.copy(busy = true, error = null)) }
        viewModelScope.launch {
            try {
                // WebView 里刚种下的会话最可信，其次才是上一次存下来的
                var cookie = webPowerCookie.takeIf { it.contains("JSESSIONID") } ?: saved
                var info: ZhydService.PowerInfo? = null
                if (cookie.isNotBlank()) {
                    val attempt = runCatching { withContext(Dispatchers.IO) { ZhydService.fetch(cookie) } }
                    info = attempt.getOrNull()
                    val failure = attempt.exceptionOrNull()
                    // 只有「会话失效」才值得换 ticket；网络错误重试也是一样的结果
                    if (info == null && (failure as? ApiException)?.auth != true) {
                        throw failure ?: ApiException(false, "读取电费失败")
                    }
                }
                if (info == null) {
                    // 先试纯 HTTP 的 CAS 重定向（快）；CAS 有时候不认带出去的 TGC，
                    // 再让 WebView 自己走一遍 —— 会话在它自己的罐子里，CAS 一定认。
                    val session = withContext(Dispatchers.IO) { ZhydService.loginFromSso(idsCookie) }
                        ?: ZhydWebSession.obtain(store.appContext)
                        ?: throw ApiException(true, "统一身份认证需重新登录")
                    cookie = session
                    info = withContext(Dispatchers.IO) { ZhydService.fetch(cookie) }
                }
                val data = info ?: throw ApiException(false, "读取电费失败")
                val at = System.currentTimeMillis()
                withContext(Dispatchers.IO) {
                    store.zhydCookie = cookie
                    store.powerBuilding = data.building
                    store.powerRoom = data.room
                    store.powerKwh = data.kwh
                    store.powerMoney = data.money
                    store.powerSubsidy = data.subsidy
                    store.powerSubsidyMoney = data.subsidyMoney
                    store.powerAt = at
                }
                _state.update {
                    it.copy(
                        power = it.power.copy(
                            building = data.building,
                            room = data.room,
                            kwh = data.kwh,
                            money = data.money,
                            subsidy = data.subsidy,
                            subsidyMoney = data.subsidyMoney,
                            at = at,
                            busy = false,
                            error = null,
                        ),
                    )
                }
            } catch (e: Exception) {
                val auth = (e as? ApiException)?.auth == true
                // 会话失效：清掉 cookie，但**上次的数字留着**（和校园卡一致）
                if (auth) store.zhydCookie = ""
                _state.update {
                    it.copy(
                        power = it.power.copy(
                            busy = false,
                            error = if (auth) "统一身份未登录，请重新绑定校园卡" else (e.message ?: "读取电费失败"),
                        ),
                    )
                }
            }
        }
    }

    /** 解绑：cookie 和余额一起清掉。 */
    open fun unbindCard() {
        store.clearCard()
        // 电费走同一套统一身份认证：解绑时一起清掉会话与缓存数字
        store.clearPower()
        // 解绑也要清 WebView 会话：否则点「绑定」时会带着上一个人的一校通会话自动回跳，
        // 拿回来的还是同一个人的卡 —— 换人绑定就成了空操作。
        WebSession.clear()
        // 这是用户主动退出统一身份：凭证与定时刷新一起停，否则下次开屏又会静默登回去。
        // 教务用的是独立 Scope，不受影响。
        viewModelScope.launch(Dispatchers.IO) { store.secrets.forget(SecretStore.Scope.Sso) }
        store.autoCardRefreshOn = false
        _state.update {
            it.copy(
                card = CardUi(),
                power = PowerUi(),
                cardRefresh = it.cardRefresh.copy(enabled = false),
                toast = "已解绑校园卡",
            )
        }
    }

    /**
     * 界面消费完 [CardUi.bindRequest] 后归零。
     *
     * 旧做法是「原样保留计数」，理由是 LaunchedEffect 认「值变了」——但 Activity
     * 重建后 effect 会带着旧值重跑，绑定页就在没人点「绑定」时自己弹出来。
     * 归零后下次绑定 0→1 照样触发，没有副作用。
     */
    open fun consumeCardBindRequest() =
        _state.update { it.copy(card = it.card.copy(bindRequest = 0L)) }

    /**
     * 读取外观模式。
     *
     * 旧版存的是「模式 + 亮色主题 + 暗色主题」三件套，还更早存过一个主题名。
     * 迁移规则只有一句：**当时屏幕上是深色，现在还深色；其余一律落到亮色**。
     * 空串表示还没迁移过，用旧主题名翻译一次后写回。
     */
    private fun loadThemeMode(): ThemeMode {
        val raw = store.themeMode.trim()
        if (raw.isEmpty()) {
            val mode = if (legacyDark(store.legacyTheme)) ThemeMode.Dark else ThemeMode.Light
            store.themeMode = mode.name
            store.clearLegacyTheme()
            return mode
        }
        return when (raw.lowercase()) {
            "dark" -> ThemeMode.Dark
            "light" -> ThemeMode.Light
            "system" -> ThemeMode.System
            // 旧版有一段时间把主题名直接写进了模式字段
            else -> if (legacyDark(raw)) ThemeMode.Dark else ThemeMode.Light
        }.also { store.themeMode = it.name }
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
        store.themeMode = mode.name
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
        store.fontScale = value.name
        touchPrefs()
        _state.update { it.copy(fontScale = value) }
    }

    /** dock 外观是设备偏好，切换后立即落盘，不必等退出。 */
    open fun setDockStyle(style: DockStyle) {
        store.dockStyle = style.name
        touchPrefs()
        _state.update { it.copy(dockStyle = style) }
    }

    /** 触感反馈同样是设备偏好：开关一拨，下一次点击就生效。 */
    /**
     * 定时刷新开关。scope 只有 `edu` / `card` 两种，两句账户各一套。
     *
     * 打开时把「上次触发时间」记成现在：不是立刻刷一次，而是从这一刻开始计时，
     * 用户点开关的动作不会被当成一次刷新请求。
     */
    open fun setAutoRefresh(scope: String, on: Boolean) {
        val now = System.currentTimeMillis()
        if (scope == "card") {
            store.autoCardRefreshOn = on
            if (on) store.autoCardRefreshAt = now
            _state.update {
                it.copy(cardRefresh = it.cardRefresh.copy(enabled = on, at = if (on) now else it.cardRefresh.at))
            }
        } else {
            store.autoEduRefreshOn = on
            if (on) store.autoEduRefreshAt = now
            _state.update {
                it.copy(eduRefresh = it.eduRefresh.copy(enabled = on, at = if (on) now else it.eduRefresh.at))
            }
        }
        touchPrefs()
    }

    /** 改间隔。改完重新计时，避免刚改完就立刻触发一次。 */
    open fun setAutoRefreshMinutes(scope: String, minutes: Int) {
        val value = minutes.coerceIn(15, 1440)
        val now = System.currentTimeMillis()
        if (scope == "card") {
            store.autoCardRefreshMinutes = value
            store.autoCardRefreshAt = now
            _state.update { it.copy(cardRefresh = it.cardRefresh.copy(minutes = value, at = now)) }
        } else {
            store.autoEduRefreshMinutes = value
            store.autoEduRefreshAt = now
            _state.update { it.copy(eduRefresh = it.eduRefresh.copy(minutes = value, at = now)) }
        }
        touchPrefs()
    }

    /**
     * 到点就只刷对应账户。
     *
     * 教务走 [refresh] 的 `withCard = false` 分支；统一身份走 [refreshCard]。
     * 没登录/没绑定的账户不反复重试，只把计时推到现在。
     */
    private fun checkAutoRefresh() {
        val now = System.currentTimeMillis()
        val edu = _state.value.eduRefresh
        if (edu.due(now)) {
            store.autoEduRefreshAt = now
            _state.update { it.copy(eduRefresh = it.eduRefresh.copy(at = now)) }
            // 会话失效但存过密码：定时刷新也要能把教务自动登回来
            val canEdu = store.cookie.isNotBlank() ||
                (store.sessionExpired && store.secrets.has(SecretStore.Scope.Edu))
            if (canEdu) {
                refresh(silent = true, withCard = false)
            }
        }
        val card = _state.value.cardRefresh
        if (card.due(now)) {
            store.autoCardRefreshAt = now
            _state.update { it.copy(cardRefresh = it.cardRefresh.copy(at = now)) }
            // 只刷新已有会话；**不自动登录统一身份**（可能触发企业微信动态码）
            if (store.cardBound) refreshCard()
        }
    }

    open fun setHaptics(on: Boolean) {
        store.haptics = on
        touchPrefs()
        _state.update { it.copy(haptics = on) }
    }

    /** 概览称呼在「真实姓名 / 昵称」之间切换。 */
    open fun setNameMode(mode: NameMode) {
        store.nameMode = mode.name
        touchPrefs()
        _state.update { it.copy(nameMode = mode) }
    }

    /**
     * 改昵称。空串是合法值（等于「不设昵称」，概览回落成「同学」），
     * 所以这里不做 ifBlank 兜底，只在写盘时 trim。
     */
    open fun setNickname(value: String) {
        val name = value.trim()
        store.nickname = name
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
        store.prefAt = System.currentTimeMillis()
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
        store.navOrder = next.encodeOrder()
        touchPrefs()
        store.navHidden = next.encodeHidden()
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
        store.overviewOrder = next.encodeOrder()
        touchPrefs()
        store.overviewHidden = next.encodeHidden()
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
        store.cookie = cookie
        store.sessionExpired = false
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
        refresh(silent = true)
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
        // **两个账号一起退**：教务 + 智慧洛理。用户点的是「退出登录」，不是「退出教务」——
        // 留着另一个账号的 cookie 与余额，等于把上一个人的一卡通留在设备上。
        //
        // 清的是「登录信息」，不是「数据」：快照、手动考试、WebDAV 配置、设备偏好全留，
        // 退出后仍能浏览缓存、手动上传下载。
        store.clearCookie()
        // 校园卡清一整份（含余额、姓名、卡号与 cardEverBound）：只清 cookie 而把余额数字
        // 留在盘上的话，换个人登录仍能看到上一个人的消费余额 —— [Store.clearAll] 的注释
        // 与 README 都写明了这条。
        store.clearCard()
        // 主动退出登录 = 不再自动登录：两套密码一起清，否则下次开屏又静默登回去了
        store.secrets.forgetAll()
        // 姓名/学号也是账号信息：留着就还能在盘上看到「上一个登录的人是谁」
        store.userName = ""
        store.userId = ""
        store.sessionExpired = false
        // 账号都退了，定时刷新也一并停掉；凭证已清，不会再有静默登录
        store.autoEduRefreshOn = false
        store.autoCardRefreshOn = false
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
                eduAuto = EduAutoUi(),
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
        val dark = _state.value.dark
        val themeMode = _state.value.themeMode
        val fontScale = _state.value.fontScale
        val dockStyle = _state.value.dockStyle
        val nav = _state.value.nav
        val overview = _state.value.overview
        val haptics = _state.value.haptics
        val nameMode = _state.value.nameMode
        val nickname = _state.value.nickname
        store.clearAll()
        store.clearDav()
        // 连 WebView 的会话一起清：完全退出之后点「登录」必须重新输密码
        WebSession.clear()
        sessionGeneration++
        _route.value = nav.visible.firstOrNull() ?: Route.Overview
        _state.update {
            UiState(
                phase = Phase.NeedLogin,
                dark = dark,
                themeMode = themeMode,
                fontScale = fontScale,
                dockStyle = dockStyle,
                haptics = haptics,
                nameMode = nameMode,
                nickname = nickname,
                nav = nav,
                overview = overview,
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
                autoLoginMissing()
                if (gen != sessionGeneration) return@launch

                val cookie = store.cookie
                // 定时刷新可以只刷教务：这时不要把校园卡的 cookie 带进来，也不要它参与成败判定
                val cardCookie = if (withCard) store.cardCookie else ""
                val hasJw = cookie.isNotBlank()
                val hasCard = withCard && cardCookie.isNotBlank()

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
                    val expired = store.sessionExpired || store.cardEverBound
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
                    if (expired) fetchFromWebDavFallback()
                    if (!silent) clearMarkLater()
                    return@launch
                }

                val jwResult = if (hasJw) {
                    runCatching { withContext(Dispatchers.IO) { DataService.build(cookie) } }
                        .onFailure { if ((it as? ApiException)?.auth == true) { store.clearCookie(); store.sessionExpired = true } }
                } else {
                    Result.failure(ApiException(true, "教务未登录"))
                }
                val jwAuthFailed = (jwResult.exceptionOrNull() as? ApiException)?.auth == true
                val snapshot = jwResult.getOrNull()
                // 拉数据这段时间里用户退出了：这次结果已经作废，别往盘上写
                if (gen != sessionGeneration) return@launch
                // 一卡通单独刷余额（不管教务成败）。**保留异常**，别用 isSuccess 吞掉 ——
                // 否则「一卡通登录态失效」检测不到，界面还显示「已绑定」，要等用户手动
                // 进设置点一次「刷新余额」（走 fetchCard）才纠正过来。
                val cardResult = if (hasCard) {
                    runCatching { withContext(Dispatchers.IO) { CardService.fetch(store.cardCookie) } }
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
                    // 和 fetchCard() 保持一致：清 cookie、留余额数字、界面给「重新绑定」
                    store.cardCookie = ""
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
                val jwExpected = hasJw || store.sessionExpired
                val cardExpected = withCard && (hasCard || store.cardEverBound)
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
                    store.sessionExpired = false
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
                            jwAuthFailed || !store.loggedIn -> Phase.NeedLogin
                            else -> Phase.Failed
                        },
                        snapshot = snapshot ?: it.snapshot,
                        refreshing = false,
                        error = if (anyFailure) detail.ifBlank { reason } else null,
                        // 只读 = 「没有可用登录态」或「这次没刷到，数据不是实时」；
                        // 有缓存才有得看，没缓存时只读没有意义。
                        readOnly = hasCache && (jwFailed || !store.loggedIn),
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
                            cardAuthFailed -> it.card.copy(bound = false, busy = false, error = "登录已失效，请到设置里重新登录")
                            cardOk -> loadCard()
                            else -> it.card
                        },
                    )
                }
                // 教务 cookie 被服务端判掉：存过密码就静默重登一次，
                // 成功后会自己再跑一遍刷新，把这次该拿的数据补回来。
                if (jwAuthFailed && store.secrets.has(SecretStore.Scope.Edu)) {
                    retryJwWithAuto(report = !silent)
                }
                // 电费与校园卡同源（统一身份认证）：这次带上了卡这一侧，就顺手把电费也续上
                if (withCard && (store.zhydBound || store.cardEverBound)) fetchPower()
                // 校园卡会话失效不自动重登：状态里已经提示去设置手动登录
                if (!silent) clearMarkLater()
                // 任一方刷成功都上传：云端永远是最新一份
                if (anySuccess) uploadIfConfigured()
                // 两个已登录账户都失败（或压根没登录）→ WebDAV 兜底，至少能看到数据
                if (!anySuccess) fetchFromWebDavFallback()
            } finally {
                refreshGuard.set(false)
            }
        }
    }

    /**
     * WebDAV 兜底：只在两个账户都失效时才走这里。
     *
     * 它**不**替代「刷新」——只是给一个「至少能看到数据」的退路。成功后不显示对号，
     * 因为教务并没有真的登录；界面上的黄三角还在。
     *
     * **完全静默落盘，不弹任何确认、不比新旧**：
     * 用户点「刷新」，期望是「给我数据」。刷新成功后新数据自动上传到云端，
     * 所以云端就是最新的那份；两个账户失效时兜底拉一次，云端那份也是最新的 ——
     * 弹一句「云端数据比本机旧、会覆盖」纯属无意义的噪音。
     *
     * 只有**手动点「从云端下载」**才弹确认（见 [davDownload]）：那才是用户明确
     * 要「取一份特定版本」。
     */
    private fun fetchFromWebDavFallback() {
        if (!_state.value.dav.configured) return
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) { WebDavClient(davConfig()).download() } ?: return@launch
                val bundle = SyncBundle.decode(file.body) ?: return@launch
                // **直接落盘**：不设 pendingImport、不弹确认
                withContext(Dispatchers.IO) {
                    val snapshot = bundle.snapshot
                    if (snapshot != null) store.writeSnapshot(snapshot)
                    val manual = bundle.manualExams.filter { it.manual }
                    if (manual.isNotEmpty()) store.writeManualExams(manual)
                    bundle.card?.let { store.importCard(it) }
                    store.importPrefs(bundle.prefs)
                    store.davLastSyncAt = System.currentTimeMillis()
                }
                val syncedAt = store.davLastSyncAt
                // 落盘后把内存状态刷新一遍
                val restored = store.readSnapshot()
                _state.update {
                    it.copy(
                        snapshot = restored ?: it.snapshot,
                        manualExams = store.readManualExams(),
                        card = loadCard(),
                        dark = loadThemeMode().let { mode -> themeDark(mode) },
                        themeMode = ThemeMode.of(store.themeMode),
                        fontScale = FontScale.of(store.fontScale),
                        dockStyle = DockStyle.of(store.dockStyle),
                        haptics = store.haptics,
                        nav = NavLayout.parse(store.navOrder, store.navHidden),
                        overview = OverviewLayout.parse(store.overviewOrder, store.overviewHidden),
                        weekIndex = if (restored != null) weekIndexOfToday(restored) else it.weekIndex,
                        lastSyncAt = store.dataAt,
                        // **界面读的是 state，磁盘写了不够**：同步刷新 dav.lastAt，
                        // 否则「同步状态」里的 WebDAV 时间会停在旧值
                        dav = it.dav.copy(lastAt = syncedAt),
                    )
                }
            } catch (_: Exception) {
                // 兜底失败不要打扰用户：黄三角已经在提醒「教务没登录」了
            }
        }
    }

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

        /** 等用户填动态码的上限；超时就当中止，避免协程一直挂着。 */
        private const val CODE_TIMEOUT_MS = 3 * 60 * 1000L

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
