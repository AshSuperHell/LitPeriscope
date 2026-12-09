package com.luolit.app.ui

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
import com.luolit.app.data.AppContainer
import com.luolit.app.data.AppEvent
import com.luolit.app.login.CardPayWebActivity
import com.luolit.app.login.CheckinWebActivity
import com.luolit.app.ui.checkin.CheckinViewModel
import java.io.File
import ui.feice.mochi.basic.MochiToastState

/**
 * 一次性事件的总出口，从 `MainActivity` 里拆出来。
 *
 * `AppEvents` 从 M2 就存在，但**曾经没有任何订阅方** —— 十几个
 * `events.toast(...)`（预约成功、签到成功、探针结果）全部被静默丢掉，
 * `OpenWeb` 更是让「打开官方查寝页」点了毫无反应。事件通道只写不读，
 * 表现出来的就是「点了没反应也不报错」，正是这个项目已经踩过两次的坑。
 *
 * Toast 的宿主状态由调用方创建并渲染；这里只消费事件、拉起需要结果页的 Activity。
 */
@Composable
internal fun AppEventEffects(
    container: AppContainer,
    checkinVm: CheckinViewModel,
    toastState: MochiToastState,
) {
    val context = LocalContext.current

    val checkinWebLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        // 网页登录回来：可能拿到了新会话，让它重新读一次状态
        checkinVm.onWebResult(result.resultCode == Activity.RESULT_OK)
    }

    // 官方澡堂页复用同一个 WebView 容器：共享 CookieManager，已有统一身份会话可直接进。
    // 回来时刷新一次，官方页里刚做的预约/退订就能立刻反映到列表。
    val bathWebLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        container.bath.refresh()
    }

    // 支付页。校园卡与电费**共用这一个 launcher**：它们都是「打开后端给的
    // 支付地址 → 用户付完 → 回来拉一次余额」，差别只在标题与回来时刷哪边。
    //
    // 回来时两边都刷：一次充值只会成功一边，但多刷一次便宜的 GET 远比
    // 「充完电费，电费卡还是旧数字」要好。`onPayReturned()` 自己会先等
    // 当前刷新跑完再拉，所以不会和并发冲突。
    val payLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        container.card.onPayReturned()
        container.power.onPayReturned()
    }

    LaunchedEffect(container) {
        // 同步提示节流：自动上传跟着改设置走，连续调几次就会连弹好几次。
        // 同样的文字 20 秒内只播一次，用户才不会觉得在刷屏。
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
                    // 查寝官方页：有专门的 Activity —— 它会共享 CookieManager、
                    // 自动放行定位权限，并在落地后把新会话写回磁盘。
                    // 换成通用浏览器就没有这些效果，签到仍会失败。
                    "checkin" -> checkinWebLauncher.launch(
                        Intent(context, CheckinWebActivity::class.java),
                    )

                    // 澡堂官方页：同一个容器，只是换 URL / 标题，且不碰 xsfw 会话
                    "bath" -> bathWebLauncher.launch(
                        Intent(context, CheckinWebActivity::class.java)
                            .putExtra(CheckinWebActivity.EXTRA_URL, event.url)
                            .putExtra(CheckinWebActivity.EXTRA_TITLE, "官方澡堂")
                            .putExtra(CheckinWebActivity.EXTRA_CHECKIN_MODE, false),
                    )

                    else -> Unit
                }
                // 支付页走自己的 Activity：它要处理「跳农行 App 再回来」、
                // 只对特定域名注入 JS 桥，还要在 `onPause` 之后正确收尾。
                // 换成通用 WebView 就拿不到支付结果，充值会卡在首页。
                is AppEvent.OpenPay -> payLauncher.launch(
                    Intent(context, CardPayWebActivity::class.java)
                        .putExtra(CardPayWebActivity.EXTRA_PAY_URL, event.url)
                        .putExtra(
                            CardPayWebActivity.EXTRA_TITLE,
                            if (event.tag == "power") "寝室电费充值" else "校园卡充值 · 农行掌银",
                        ),
                )

                // 外部下载 / 发行页：交给系统浏览器，不需要应用自己申请安装未知来源权限
                is AppEvent.OpenExternal -> {
                    val intent = Intent(Intent.ACTION_VIEW, event.url.toUri()).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(intent) }.onFailure {
                        toastState.show("未能打开浏览器，请手动访问下载页")
                    }
                }

                // 应用内下载完的 APK：用 FileProvider 交给系统安装器。
                // 没开「安装未知应用」时先跳到本应用的授权页 —— 否则点了安装没反应，
                // 用户只会以为下载坏了。
                is AppEvent.InstallApk -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                        !context.packageManager.canRequestPackageInstalls()
                    ) {
                        val settings = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            "package:${context.packageName}".toUri(),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(settings) }
                        toastState.show("请允许「洛理Lite」安装应用，然后回来再点安装")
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
