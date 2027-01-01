package com.openlit.litkoi.ui

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.openlit.litkoi.data.AppContainer
import com.openlit.litkoi.data.AppEvent
import com.openlit.litkoi.login.CardPayWebActivity
import com.openlit.litkoi.login.CheckinWebActivity
import com.openlit.litkoi.ui.attendance.AttendanceViewModel
import com.openlit.litkoi.ui.checkin.CheckinViewModel
import java.io.File
import ui.feice.mochi.basic.MochiToastState

@Composable
internal fun AppEventEffects(
    container: AppContainer,
    checkinVm: CheckinViewModel,
    attendanceVm: AttendanceViewModel,
    toastState: MochiToastState,
) {
    val context = LocalContext.current

    val checkinWebLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        checkinVm.onWebResult(result.resultCode == Activity.RESULT_OK)
    }

    val attendanceWebLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        attendanceVm.onWebResult(result.resultCode == Activity.RESULT_OK)
    }

    val bathWebLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        container.bath.refresh()
    }

    //当前刷新跑完再拉，所以不会和并发冲突。
    val payLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        container.card.onPayReturned()
        container.power.onPayReturned()
    }

    LaunchedEffect(container) {
        var lastSyncText: String? = null
        var lastSyncAt = 0L
        container.events.flow.collect { event ->
            when (event) {
                is AppEvent.Toast -> toastState.show(event.text)
                is AppEvent.SyncToast -> {
                    val now = System.currentTimeMillis()
                    if (event.text != lastSyncText || now - lastSyncAt > 20_000L) {
                        lastSyncText = event.text
                        lastSyncAt = now
                        toastState.show(event.text)
                    }
                }
                is AppEvent.OpenWeb -> when (event.tag) {
                    "checkin" -> checkinWebLauncher.launch(
                        Intent(context, CheckinWebActivity::class.java),
                    )

                    "attendance" -> attendanceWebLauncher.launch(
                        Intent(context, CheckinWebActivity::class.java)
                            .putExtra(CheckinWebActivity.EXTRA_URL, event.url)
                            .putExtra(CheckinWebActivity.EXTRA_TITLE, "官方签到")
                            .putExtra(CheckinWebActivity.EXTRA_ATTENDANCE_MODE, true),
                    )

                    "bath" -> bathWebLauncher.launch(
                        Intent(context, CheckinWebActivity::class.java)
                            .putExtra(CheckinWebActivity.EXTRA_URL, event.url)
                            .putExtra(CheckinWebActivity.EXTRA_TITLE, "官方澡堂")
                            .putExtra(CheckinWebActivity.EXTRA_CHECKIN_MODE, false),
                    )

                    else -> Unit
                }
                is AppEvent.OpenPay -> payLauncher.launch(
                    Intent(context, CardPayWebActivity::class.java)
                        .putExtra(CardPayWebActivity.EXTRA_PAY_URL, event.url)
                        .putExtra(
                            CardPayWebActivity.EXTRA_TITLE,
                            if (event.tag == "power") "寝室电费充值" else "校园卡充值 · 农行掌银",
                        ),
                )

                is AppEvent.OpenExternal -> {
                    val intent = Intent(Intent.ACTION_VIEW, event.url.toUri()).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(intent) }.onFailure {
                        toastState.show("未能打开浏览器，请手动访问下载页")
                    }
                }

                //没开「安装未知应用」时先跳到本应用的授权页，否则点了安装没反应
                is AppEvent.InstallApk -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                        !context.packageManager.canRequestPackageInstalls()
                    ) {
                        val settings = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            "package:${context.packageName}".toUri(),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(settings) }
                        toastState.show("请允许「洛鲤」安装应用，然后回来再点安装")
                        return@collect
                    }
                    val file = File(event.path)
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file,
                    )
                    val install = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(install) }.onFailure {
                        toastState.show("未能启动安装器，安装包在缓存里可能已被清理")
                    }
                }
            }
        }
    }
}
