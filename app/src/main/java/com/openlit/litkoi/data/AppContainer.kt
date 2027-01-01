package com.openlit.litkoi.data

import android.content.res.Configuration
import com.openlit.litkoi.core.data.sync.SyncChannel
import com.openlit.litkoi.data.attendance.AttendanceController
import com.openlit.litkoi.data.campus.BathController
import com.openlit.litkoi.data.campus.CampusCoordinator
import com.openlit.litkoi.data.campus.CardController
import com.openlit.litkoi.data.campus.PowerController
import com.openlit.litkoi.data.campus.SsoController
import com.openlit.litkoi.data.chaoxing.HomeworkController
import com.openlit.litkoi.data.charger.ChargerController
import com.openlit.litkoi.data.checkin.CheckinController
import com.openlit.litkoi.data.dav.DavController
import com.openlit.litkoi.data.edu.EduAuthController
import com.openlit.litkoi.data.edu.EduController
import com.openlit.litkoi.data.exams.ExamController
import com.openlit.litkoi.data.onboarding.OnboardingController
import com.openlit.litkoi.data.settings.AppearanceController
import com.openlit.litkoi.data.settings.DiagnosticController
import com.openlit.litkoi.data.settings.NotifyController
import com.openlit.litkoi.data.settings.RefreshController
import com.openlit.litkoi.data.settings.UpdateController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppContainer(val store: Store) {

    val events = AppEvents()

    val gate = SessionGate()

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val onboarding: OnboardingController by lazy { OnboardingController(store) }

    val dav: DavController by lazy { DavController(store, appScope, events) }

    //系统深浅在构造时从资源配置里读一次，避免「跟随系统」的用户在首帧闪一下浅色； 之后由 MainActivity 通过 AppearanceController.onSystemDark 持续同步。
    val appearance: AppearanceController by lazy {
        AppearanceController(store, systemDark = systemDarkNow()).also {
            //外观只属于设置那一路：不能顺手把考试和课表也重传一遍
            it.onChanged = { dav.autoSync(setOf(SyncChannel.Prefs)) }
        }
    }

    private val _scheduleViewMode = MutableStateFlow(store.preference.scheduleViewMode)
    val scheduleViewMode: StateFlow<String> = _scheduleViewMode.asStateFlow()

    fun setScheduleViewMode(modeKey: String) {
        if (store.preference.scheduleViewMode == modeKey && _scheduleViewMode.value == modeKey) return
        store.preference.scheduleViewMode = modeKey
        _scheduleViewMode.value = modeKey
    }

    private fun systemDarkNow(): Boolean =
        store.appContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES

    val notify: NotifyController by lazy {
        NotifyController(store, events, gate, appScope).also {
            it.onProbeFinished = {
                card.reload()
                power.reload()
                checkin.reload()
                attendance.reload()
                edu.reloadFromStore()
                eduAuth.reload()
                sso.reload()
            }
            it.onChanged = { dav.autoSync(setOf(SyncChannel.Prefs)) }
        }
    }

    val update: UpdateController by lazy { UpdateController(appScope, events, store) }

    val refresh: RefreshController by lazy {
        RefreshController(store, events).also {
            it.onChanged = { dav.autoSync(setOf(SyncChannel.Prefs)) }
        }
    }

    val diagnostic: DiagnosticController by lazy { DiagnosticController(store, events, appScope) }

    val eduAuth: EduAuthController by lazy { EduAuthController(store, events, gate, appScope) }

    val edu: EduController by lazy {
        EduController(store, events, gate, appScope, card, power, dav, sso, notify, eduAuth).also {
            it.onCardStale = { card.refresh() }
            it.onPowerStale = { power.fetch() }
            it.onCheckinStale = { checkin.refreshStatus() }
            it.onSessionChanged = ::resetSessionBusy
            eduAuth.onLoginSucceeded = { it.onAutoLoginSucceeded() }
            eduAuth.onRefreshRequested = { silent -> it.refresh(silent = silent) }
            eduAuth.onSsoChanged = { sso.reload() }
        }
    }

    fun resetSessionBusy() {
        edu.resetBusy()
        card.resetBusy()
        power.resetBusy()
        checkin.resetBusy()
        attendance.resetBusy()
        bath.resetBusy()
        homework.resetBusy()
        sso.resetBusy()
        eduAuth.reset()
    }

    val checkin: CheckinController by lazy {
        CheckinController(store, events, gate, appScope)
    }

    val attendance: AttendanceController by lazy {
        AttendanceController(store, events, gate, appScope)
    }

    val chargers: ChargerController by lazy {
        ChargerController(store, appScope)
    }

    val homework: HomeworkController by lazy {
        HomeworkController(store, gate, appScope)
    }

    val exams: ExamController by lazy {
        ExamController(store, events).also {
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

    val bath: BathController by lazy {
        BathController(
            store = store,
            events = events,
            gate = gate,
            scope = appScope,
            card = card,
            onEnableKeepAlive = { notify.setKeepAlive(true) },
        )
    }

    val sso: SsoController by lazy {
        SsoController(store, events, gate, appScope).also {
            it.onAccountChanged = {
                resetSessionBusy()
                card.reset()
                power.reset()
                bath.reset()
                checkin.reset()
                attendance.reset()
                homework.reset()
                edu.reloadFromStore()
            }
        }
    }

    val campus: CampusCoordinator by lazy {
        CampusCoordinator(store, events, gate, appScope, card, power, bath, sso)
    }
}
