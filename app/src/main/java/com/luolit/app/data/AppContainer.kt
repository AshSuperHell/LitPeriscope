package com.luolit.app.data

import android.content.res.Configuration
import com.luolit.app.core.data.sync.SyncChannel
import com.luolit.app.data.campus.BathController
import com.luolit.app.data.campus.CampusCoordinator
import com.luolit.app.data.campus.CardController
import com.luolit.app.data.campus.PowerController
import com.luolit.app.data.campus.SsoController
import com.luolit.app.data.chaoxing.HomeworkController
import com.luolit.app.data.charger.ChargerController
import com.luolit.app.data.checkin.CheckinController
import com.luolit.app.data.dav.DavController
import com.luolit.app.data.edu.EduAuthController
import com.luolit.app.data.edu.EduController
import com.luolit.app.data.exams.ExamController
import com.luolit.app.data.onboarding.OnboardingController
import com.luolit.app.data.settings.AppearanceController
import com.luolit.app.data.settings.DiagnosticController
import com.luolit.app.data.settings.NotifyController
import com.luolit.app.data.settings.RefreshController
import com.luolit.app.data.settings.UpdateController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 应用级依赖容器（手写，不引 Hilt）。
 *
 * 为什么不用 DI 框架：这里一共十来个对象、依赖关系是一棵浅树，注解处理器带来的构建时间
 * 与「注入点在哪」的阅读成本，比手写一行 `by lazy` 高得多。
 *
 * **职责边界**：
 *  - 容器只做「创建并持有」，不持有界面状态；每个 Controller 自己管自己的 `StateFlow`。
 *  - 容器在 `Application` 里创建一次，进程内唯一；Activity 重建不影响它。
 *  - 作用域是进程级的：这些 Controller 的协程本来就该活到进程结束（比如退出登录后
 *    还在飞的刷新要能被代际判断挡掉），跟某个 Activity 或 ViewModel 的生死无关。
 *
 * M1–M7 迁移结束后，`TaskViewModel` 是**最终**的外壳：只剩跨页共享状态、概览排布与
 * 退出登录这类要同时动所有块的动作，不再承担各域数据编排。不要因为「它还在」就以为
 * 迁移没做完，也不要再往它上面加转发方法。
 */
class AppContainer(val store: Store) {

    /** 一次性事件（提示、拉起登录、打开网页）。 */
    val events = AppEvents()

    /** 账号代际，所有 Controller 共用同一个数。 */
    val gate = SessionGate()

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 首次使用引导的独立本机进度。与账号和网盘解耦。 */
    val onboarding: OnboardingController by lazy { OnboardingController(store) }

    /**
     * WebDAV 同步：独立一块，和教务、校园卡都无关。
     *
     * 导入成功后要重读的是教务那一块（快照、周次、偏好），那部分还在 `TaskViewModel`
     * 手里，所以由它启动时把 [DavController.onImported] 挂上。
     */
    val dav: DavController by lazy { DavController(store, appScope, events) }

    /**
     * 外观与称呼：设备偏好，不随账号变化，所以没有 `reset()`。
     *
     * 系统深浅在构造时从资源配置里读一次，避免「跟随系统」的用户在首帧闪一下浅色；
     * 之后由 `MainActivity` 通过 [AppearanceController.onSystemDark] 持续同步。
     */
    val appearance: AppearanceController by lazy {
        AppearanceController(store, systemDark = systemDarkNow()).also {
            // 外观只属于设置那一路：不能顺手把考试和课表也重传一遍
            it.onChanged = { dav.autoSync(setOf(SyncChannel.Prefs)) }
        }
    }

    /** 课表视图模式（week / day）的唯一流：切视图自动触发防抖上传，WebDAV 导入后原地更新。 */
    private val _scheduleViewMode = MutableStateFlow(store.preference.scheduleViewMode)
    val scheduleViewMode: StateFlow<String> = _scheduleViewMode.asStateFlow()

    fun setScheduleViewMode(modeKey: String) {
        if (store.preference.scheduleViewMode == modeKey && _scheduleViewMode.value == modeKey) return
        store.preference.scheduleViewMode = modeKey
        store.preference.prefAt = System.currentTimeMillis()
        _scheduleViewMode.value = modeKey
        dav.autoSync(setOf(SyncChannel.Prefs))
    }

    fun reloadScheduleViewMode() {
        _scheduleViewMode.value = store.preference.scheduleViewMode
    }

    private fun systemDarkNow(): Boolean =
        store.appContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES

    /**
     * 提醒与保活探针。
     *
     * 探针跑完可能换回新的统一身份会话，校园卡与电费要重读磁盘；那两块不归它管，
     * 所以在这里把回调接上，而不是让 `NotifyController` 反过来依赖两个校园卡控制器。
     */
    val notify: NotifyController by lazy {
        NotifyController(store, events, gate, appScope).also {
            it.onProbeFinished = {
                card.reload()
                power.reload()
                checkin.reload()
            }
            it.onChanged = { dav.autoSync(setOf(SyncChannel.Prefs)) }
        }
    }

    /** 检查更新：与账号、教务、网盘都无关的独立一块。 */
    val update: UpdateController by lazy { UpdateController(appScope, events, store) }

    /**
     * 后台定时刷新的开关与间隔（教务 / 校园卡）。
     *
     * 它**不持有调度器**：调度器在 `TaskViewModel` 里，`viewModelScope` 死了就该停。
     * 这个 controller 只负责让设置页读写同一份偏好 —— 事实来源始终是偏好本身，
     * 所以两边不需要互相通知。
     */
    val refresh: RefreshController by lazy {
        RefreshController(store, events).also {
            // 定时刷新的开关也是设置，不该带上考试与课表
            it.onChanged = { dav.autoSync(setOf(SyncChannel.Prefs)) }
        }
    }

    /**
     * 诊断：读 `AuthLog`、看本机会话与凭证状态。
     *
     * 它**不改任何业务状态**，只把已经在写的东西摊给用户看 ——
     * 在此之前 `AuthLog` 只有测试在读，线上问题只能靠 adb 掏日志
     * （见 `docs/DEFECTS.md` D8）。
     */
    val diagnostic: DiagnosticController by lazy { DiagnosticController(store, events, appScope) }

    /** 教务自动登录（图片验证码 OCR）：只管拿到会话，阶段流转交给 [edu]。 */
    val eduAuth: EduAuthController by lazy { EduAuthController(store, events, gate, appScope) }

    /**
     * 教务数据：快照刷新、登录 / 退出后的阶段流转，是其余所有块的底座。
     *
     * 启动补刷要动到校园卡 / 电费 / 网盘，但那些块不归它管，所以在这里把回调接上；
     * 自动登录成功后的阶段重置与补刷新同理 —— `EduAuthController` 只发信号。
     */
    val edu: EduController by lazy {
        EduController(store, events, gate, appScope, card, power, dav, sso, notify, eduAuth).also {
            it.onCardStale = { card.refresh() }
            it.onPowerStale = { power.fetch() }
            it.onCheckinStale = { checkin.refreshStatus() }
            it.onSessionChanged = ::resetSessionBusy
            eduAuth.onLoginSucceeded = { it.onAutoLoginSucceeded() }
            eduAuth.onRefreshRequested = { silent -> it.refresh(silent = silent) }
        }
    }

    fun resetSessionBusy() {
        edu.resetBusy()
        card.resetBusy()
        power.resetBusy()
        checkin.resetBusy()
        bath.resetBusy()
        homework.resetBusy()
        sso.resetBusy()
        eduAuth.reset()
    }

    val checkin: CheckinController by lazy {
        CheckinController(store, events, gate, appScope)
    }

    /** 充电桩：校园生活页的只读找桩入口，实时插座状态来自公开接口。 */
    val chargers: ChargerController by lazy {
        ChargerController(store, appScope)
    }

    /** 学习通作业：挂在「学业」页「作业」分段下，懒加载 + 5 分钟缓存。 */
    val homework: HomeworkController by lazy {
        HomeworkController(store, gate, appScope)
    }

    /**
     * 手动考试：增删改后**防抖**上传一次。
     *
     * 以前这里直接 `uploadIfConfigured()`（立即传），而其它 8 个触发点都走
     * `scheduleAutoUpload()` 的 1.5 秒防抖 —— 连点两次保存就是两次整包上传。
     */
    val exams: ExamController by lazy {
        ExamController(store, events).also {
            // 考试那一路只同步考试：不带上设置与课表
            it.onChanged = { dav.autoSync(setOf(SyncChannel.Exams)) }
        }
    }

    val card: CardController by lazy {
        CardController(
            store = store,
            events = events,
            gate = gate,
            scope = appScope,
            onSsoChanged = { sso.reload() },
        )
    }

    val power: PowerController by lazy {
        PowerController(store, events, gate, appScope)
    }

    /** 澡堂用水码：和校园卡共用会话，续签走 [card]。 */
    val bath: BathController by lazy {
        BathController(store, events, gate, appScope, card)
    }

    val sso: SsoController by lazy {
        SsoController(store, events, gate, appScope).also {
            it.onAccountChanged = {
                resetSessionBusy()
                card.reset()
                power.reset()
                bath.reset()
                checkin.reset()
                homework.reset()
                edu.reloadFromStore()
            }
        }
    }

    /** 跨域动作的入口：绑定回调、模拟掉线、重登诊断、解绑。 */
    val campus: CampusCoordinator by lazy {
        CampusCoordinator(store, events, gate, appScope, card, power, bath, sso)
    }
}
