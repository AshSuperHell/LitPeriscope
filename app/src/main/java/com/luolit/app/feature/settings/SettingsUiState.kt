package com.luolit.app.feature.settings

import androidx.compose.ui.graphics.Color
import com.luolit.app.feature.overview.OverviewLayout
import com.luolit.app.feature.overview.OverviewSection
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.AutoLoginUiState
import com.luolit.app.model.DavPreset
import com.luolit.app.model.DavUiState
import com.luolit.app.model.DiagnosticUiState
import com.luolit.app.model.NameMode
import com.luolit.app.model.NotifyUiState
import com.luolit.app.model.RefreshUiState
import com.luolit.app.model.ThemeMode
import com.luolit.app.model.UpdateUiState

/**
 * 设置页的完整状态。
 *
 * **这里只放「界面画得出来的东西」**，不放 controller 本身。原因是 `feature` 层不允许
 * import `app.data`（`FeatureBoundaryTest` 守），而且页面要能在 JVM 单测里跑 ——
 * 拿着 controller 就做不到。
 *
 * ## 为什么账户是一个独立的小结构
 *
 * 账户组要回答三个不同的问题：「我是谁」（姓名学号）、「两个账户各自还活着吗」
 * （教务 / 统一身份）、「上次读到数据是什么时候」。这三件事分别来自快照、会话与刷新时刻，
 * 在 mapper 里合好再给页面；页面不该自己拼。
 */
data class SettingsUiState(
    val account: AccountUi = AccountUi(),
    val appearance: AppearanceUiState = AppearanceUiState(),
    /**
     * 概览页卡片的顺序与显隐。
     *
     * 它**不是**设置页自己的状态：真正的持有者是外壳 `TaskViewModel`
     * （概览页直接读那条流，改完立刻生效）。这里只是把它带进来让
     * `SettingsMapper` 能画出编排页 —— 写回走 [OverviewLayoutWriter]。
     */
    val overview: OverviewLayout = OverviewLayout.Default,
    val notify: NotifyUiState = NotifyUiState(),
    /**
     * 后台定时刷新的开关与间隔。
     *
     * 单独一项、不并进 [notify]：那一组讲「提醒 + 系统让不让发通知」，缺权限时整组要
     * 一起降级；定时刷新不发通知，混进去会让「还差通知权限」那句话变成假话
     * （见 `docs/DEFECTS.md` D1）。
     */
    val refresh: RefreshUiState = RefreshUiState(),
    val dav: DavUiState = DavUiState(),
    val update: UpdateUiState = UpdateUiState.Idle,
    /**
     * 诊断：本机会话、凭证与 `AuthLog` 尾巴。
     *
     * 它单独一组、不进「关于」：关于讲的是「这是什么版本」，
     * 诊断讲的是「它现在为什么不对」—— 后者是出问题时才会翻的一页，
     * 混进关于里会让日常用户撞见一堆看不懂的日志。
     */
    val diagnostic: DiagnosticUiState = DiagnosticUiState(),
    /** 本机版本号，来自 `PackageManager`，由 ViewModel 查一次带进来。 */
    val versionName: String = "",
) {
    /** 账户与登录状态。 */
    data class AccountUi(
        val name: String = "",
        val id: String = "",
        /** 教务账户有可用 Cookie。 */
        val eduLoggedIn: Boolean = false,
        /**
         * 统一身份（校园卡）有可用 Cookie。
         *
         * 与 [eduLoggedIn] 分开显示，是因为两者**会各自单独过期** —— 这是本项目踩过最多次的
         * 状态坑：教务还活着、统一身份已经死了，界面若只说「已登录」就掩盖了余额是旧的。
         */
        val cardLoggedIn: Boolean = false,
        /** 教务判过「登录态失效」而不是用户主动退出。 */
        val expired: Boolean = false,
        /** 校园卡读到了旧数字但刷新失败（凭据过期）。这一项必须单独说，见 [cardLoggedIn]。 */
        val cardExpired: Boolean = false,
        val readOnly: Boolean = false,
        val lastSyncAt: Long = 0L,
        /**
         * 统一身份的本地凭证与自动重登开关。
         *
         * 这一段 2026-12-04 之前**在界面上完全不存在**：`SsoController.save` 与
         * `setAutoLogin` 写好了却零调用，于是 `ssoAutoLoginOn` 在生产代码里只被写成
         * `false`，`CasAutoAuth` 每次都在第一行返回 `Skipped("disabled")` ——
         * 连同 269 行滑块求解器一起，约 1285 行永远不执行。
         *
         * 它补的正是保活覆盖不到的那一档：`TGC` 有 8 小时绝对上限，探针换票延长不了，
         * 隔天打开必定失效，那时只有重新输密码。
         */
        val sso: AutoLoginUiState = AutoLoginUiState(),
        /**
         * 教务的本地凭证与自动重登开关。
         *
         * 与 [sso] 是**两份独立状态**，不是同一个东西的两个视图：教务走图片验证码、
         * 统一身份走 CAS 滑块，凭证分开存、开关分开拨，一边关掉不影响另一边。
         *
         * 这一段的遭遇和 [sso] 一模一样：`EduAuthController` 的 `saveAuto` /
         * `saveLocalOnly` / `disableAuto` 写好了却零调用（只到 `TaskViewModel` 就断了），
         * `eduAuth.ui` 也没有任何订阅者。于是自动重登**连关都关不掉** ——
         * 用户只能回登录页去取消那个默认勾选的「记住账号密码」。
         */
        val edu: AutoLoginUiState = AutoLoginUiState(),
    ) {
        /** 有任意一个账户是活的。都没有才值得在账户组顶上劝一句「去登录」。 */
        val anyLoggedIn: Boolean get() = eduLoggedIn || cardLoggedIn
    }
}

/**
 * 设置的分组页。
 *
 * 设置首页只列分组入口，点进去才是具体开关 —— 一屏平铺六组的话，最常见的那两个
 * 操作（改深浅、重登）会被二十多行淹掉。分组页与首页是同一套 [SettingsSectionUi]
 * 渲染，只是数据来源不同（见 `SettingsMapper.sectionsFor`）。
 *
 * [label] 同时用作首页入口的标题和分组页的标题栏，避免两处写法走散。
 */
enum class SettingsPage(val key: String, val label: String) {
    Account("account", "账户"),
    Appearance("appearance", "外观"),
    /**
     * 概览卡片的顺序与显隐。
     *
     * 紧跟「外观」：两者都是「首页长什么样」，只是前者管配色、这里管内容。
     * 这一页曾经**不存在**，而 `OverviewLayout` 的模型（`moved` / `withVisible` /
     * `canHide`）与持久化早就写好了 —— 三个写方法零调用，用户只能手改 shared_prefs
     * （见 `docs/DEFECTS.md` D2）。
     */
    Overview("overview", "概览卡片"),
    Notify("notify", "提醒"),
    /** 后台定时刷新。放在「提醒」旁边：两者都是「让数据自己更新」，但代价不同。 */
    Refresh("refresh", "自动刷新"),
    Dav("dav", "网盘同步"),
    About("about", "关于"),
    /** 诊断：放在最后，日常用不到，出问题时才找。 */
    Diagnostic("diagnostic", "诊断"),
    ;

    companion object {
        fun of(key: String?): SettingsPage? =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) }
    }
}

/**
 * 一行设置项要显示的东西。
 *
 * 用密封接口而不是「标题 + 开关 / 标题 + 值 + 回调」的宽结构：设置页的行长得不一样，
 * 硬套一个结构会逼出大量 `if (hasSwitch) … else …`。这里一行只描述「它是什么」，
 * 具体怎么画由 [SettingsScreen] 的 `when` 决定 —— 新增一种行时编译器会逼着补画法。
 */
sealed interface SettingsRowUi {
    val key: String
    val title: String
    val subtitle: String?

    /** 开关行。[onChange] 为空表示当前不可改（比如缺系统权限时先置灰）。 */
    data class Toggle(
        override val key: String,
        override val title: String,
        override val subtitle: String? = null,
        val checked: Boolean,
        val onChange: ((Boolean) -> Unit)? = null,
    ) : SettingsRowUi

    /** 点开推入页或执行动作。[value] 是行尾的当前值。 */
    data class Action(
        override val key: String,
        override val title: String,
        override val subtitle: String? = null,
        val value: String? = null,
        /** 破坏性操作（解绑、退出）：标题用警示色，别和日常开关长得一样。 */
        val destructive: Boolean = false,
        val onClick: () -> Unit,
    ) : SettingsRowUi

    /**
     * 可调顺序的一行：显隐开关 + 上移 / 下移。
     *
     * 为什么单独一种行而不是「两个 Action 行夹一个 Toggle」：八张卡会变成二十四行，
     * 而这一页的核心操作恰恰是「一眼看全、顺手挪」。三样东西挤在一行里，
     * 用 `MochiListRow` 的 `trailing` 槽自己拼 —— 不用 `value`，那个在
     * 有副标题时会挤进标题行（见 MEMORY 里记的坑）。
     */
    data class Sortable(
        override val key: String,
        override val title: String,
        override val subtitle: String? = null,
        val visible: Boolean,
        /** 最后一张可见的卡不能藏，界面要说明，不能只是「点了不动」。 */
        val canHide: Boolean,
        val canUp: Boolean,
        val canDown: Boolean,
        val onToggle: (Boolean) -> Unit,
        /** true = 上移，false = 下移。 */
        val onMove: (Boolean) -> Unit,
    ) : SettingsRowUi

    /** 展开选一项。[options] 是「标签 → 是否选中」，选中即生效，没有确认按钮。 */
    data class Choice(
        override val key: String,
        override val title: String,
        override val subtitle: String? = null,
        val value: String? = null,
        val options: List<Option>,
    ) : SettingsRowUi {
        data class Option(val label: String, val selected: Boolean, val onSelect: () -> Unit)
    }

    /**
     * 主题色色板：一行种子色块，点一下整套配色就换。
     *
     * 不套用 [Choice]：文字列表看不出「换成这个颜色是什么感觉」，色块必须直接画出来。
     * 渲染用 Mochi 的 `MochiSeedPalette`（每个色块是种子色生成的整套配色，不是单色圆点）。
     */
    data class Palette(
        override val key: String,
        override val title: String,
        override val subtitle: String? = null,
        /** 当前选中的种子色；null = 正在跟随壁纸取色，没有「选中」的色块。 */
        val selected: Color?,
        val onSelect: (Color) -> Unit,
    ) : SettingsRowUi

    /** 纯展示：状态、说明，点了也不该有任何事发生。 */
    data class Info(
        override val key: String,
        override val title: String,
        override val subtitle: String? = null,
        val value: String? = null,
    ) : SettingsRowUi
}

/**
 * 一个分组。
 *
 * [footer] 是 Mochi 分组底下那行小字，用来讲「为什么这个开关要在系统里再开一次」这类
 * 页面说不完的话。分组有 footer 时列表样式才完整（iOS 的 grouped list 就是这样）。
 */
data class SettingsSectionUi(
    val key: String,
    val header: String?,
    val rows: List<SettingsRowUi>,
    val footer: String? = null,
)

/**
 * 设置页的全部意图。
 *
 * 做成一个接口而不是给页面塞十几个 lambda：设置项的增删只改这里与实现方，
 * `SettingsScreen` 的签名不会跟着膨胀。
 */
interface SettingsActions {
    fun setThemeMode(mode: ThemeMode)
    fun setDynamicColor(on: Boolean)
    /** 选主题色；控制器会顺手关闭动态取色。 */
    fun setThemeSeed(seed: Color)
    fun setGlass(on: Boolean)
    fun setNameMode(mode: NameMode)

    /** 点昵称那一行：页面据此打开输入 sheet，[current] 是现在的值。 */
    fun editNickname(current: String)
    fun setNickname(value: String)
    fun setClassReminder(on: Boolean)
    fun setPowerLowAlert(on: Boolean)
    fun setCheckinReminder(on: Boolean)
    fun setKeepAlive(on: Boolean)
    fun runProbeNow()
    fun refreshNotifyHealth()

    /**
     * 缺系统权限时的三个出口。
     *
     * 页脚会说「还差通知权限 / 电池优化白名单 / 精确闹钟」，而这三条以前**没有一行能点**
     * —— 诊断得很准，用户却只能自己去系统设置里翻（`docs/DEFECTS.md` D16）。
     * 缺哪项就在「提醒」组里出现哪一行，点它直接跳过去。
     */
    fun openNotificationSettings()
    fun openBatterySettings()
    fun openExactAlarmSettings()

    /* 自动刷新：教务与校园卡各一套开关 + 间隔 */
    fun setEduRefreshOn(on: Boolean)
    fun setEduRefreshMinutes(minutes: Int)
    fun setCardRefreshOn(on: Boolean)
    fun setCardRefreshMinutes(minutes: Int)
    fun setDavPreset(preset: DavPreset)

    /* 概览卡片编排：顺序 + 显隐，改完立刻落到概览页 */
    fun moveOverviewSection(section: OverviewSection, up: Boolean)
    fun setOverviewSectionVisible(section: OverviewSection, visible: Boolean)
    fun resetOverview()

    /* 诊断：日志只读，唯一的写操作是清空 */
    fun openDiagnosticLog()
    fun copyDiagnosticLog()
    fun clearDiagnosticLog()
    fun refreshDiagnostics()

    /** 打开网盘配置表（服务器/账号/密码那几个字段在 sheet 里编辑）。 */
    fun openDavEditor()
    fun setDavServer(value: String)
    fun setDavDirectory(value: String)
    fun setDavUser(value: String)
    fun setDavPassword(value: String)
    fun setDavFile(value: String)
    fun setDavAutoUpload(on: Boolean)
    fun setDavAutoDownload(on: Boolean)
    fun davTest()
    fun davUpload()
    fun davDownload()
    fun davConfirmImport()
    fun davCancelImport()
    fun checkUpdate()
    fun dismissUpdate()
    fun requestLogin()

    /**
     * 绑定 / 重新绑定校园卡（统一身份）。
     *
     * 和 [requestLogin] 是**两件事**：教务走 `LoginActivity`，凭账号密码；
     * 校园卡走 `CardLoginActivity`，统一身份认证带验证码与设备指纹，只能 WebView 人工登。
     * 合成一个「登录」按钮的话，用户会以为登一次两个都有了 —— 而实际上
     * 余额卡会不会刷新，取决于这个单独的绑定动作。
     */
    fun bindCard()

    /**
     * 打开「保存统一身份凭证」的输入 sheet。
     *
     * 与 [bindCard] 是**互补的两条路**，不是替代关系：
     *  - [bindCard] 让人在 WebView 里手动登一次，拿到 `TGC`。这是唯一能拿到初始会话的方式；
     *  - 这一条把账号密码存进 Keystore，供 `CasAutoAuth` 在 `TGC` 八小时到期后自己重登。
     *
     * 只让人手动登、不存密码的话，隔天打开必然是「登录已失效」，而用户会以为
     * 这应用就得天天重登 —— 那正是保活做了这么多却仍然不够的地方。
     */
    fun openSsoCredentialEditor()
    fun saveSsoCredentials(account: String, password: String)

    /**
     * 清除本机存的统一身份账号密码。
     *
     * **没有「自动重登开关」这个动作，是有意的**（2026-12-05 撤掉）。判据是
     * 「本机有没有凭证」——存密码就是同意用，再要一次开关只会让「存了却从不生效」
     * 变成常态。见 `CasAutoAuth.canAttempt`。
     */
    fun clearSsoCredentials()

    /**
     * 打开「保存教务账号密码」的输入 sheet。
     *
     * 和 [openSsoCredentialEditor] 是**两个入口**，不能合成一个：两套账号密码不同、
     * 存的位置不同（`Scope.Edu` / `Scope.Sso`），合起来用户会以为填一次两个都存上了。
     *
     * 与统一身份那条还有一个实质差别：教务保存时会**当场登一次验证**（图片验证码本地
     * 识别），密码错了立刻就在 sheet 里报出来；统一身份只能存着等下次用。
     */
    fun openEduCredentialEditor()
    fun saveEduCredentials(account: String, password: String)

    /** 清除本机存的教务账号密码。 */
    fun clearEduCredentials()

    /**
     * 解绑校园卡：清掉卡、电费、澡堂、查寝与统一身份凭证。
     *
     * 页面负责二次确认（[SettingsRowUi.Action.destructive] 那一行），
     * 这里只负责真的做。它比「清除统一身份凭证」重得多：那个只清密码，
     * 余额与房号还在盘上；这个把数字一起抹掉。
     */
    fun unbindCard()

    /**
     * 清掉熔断标记，立刻再试一次统一身份自动登录。
     *
     * 存在的理由：被企业微信动态码挡住之后 `canAttempt` 会永久返回 false，
     * 而界面上原来**没有任何按钮**能让它再试一次 —— 用户只能等下次自己撞上，
     * 或者去重新存一遍凭证（那要求他记得密码）。
     */
    fun retrySsoAutoLogin()

    fun logout()
    fun fullLogout()
}

/**
 * 概览卡片排布的写入口。
 *
 * 状态真正的持有者是外壳 `TaskViewModel`（概览页直接读它那条流），
 * 而 `SettingsViewModel` 拿不到它 —— 所以这里留一个最小接口由外面注进来。
 * 三个方法名与 `TaskViewModel` 上的完全一致，那边直接 `: OverviewLayoutWriter`。
 */
interface OverviewLayoutWriter {
    fun moveOverviewSection(section: OverviewSection, up: Boolean)
    fun setOverviewSectionVisible(section: OverviewSection, visible: Boolean)
    fun resetOverview()
}