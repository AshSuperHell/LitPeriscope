package com.luolit.app.feature.settings

import com.luolit.app.model.DiagnosticUiState
import com.luolit.app.model.UpdateUiState

/** 设置页的关于与诊断两组。入口仍由 `SettingsMapper` 组装。 */

/**
 * 诊断：本机会话 / 凭证状态 + 日志。
 *
 * 这一页之前**不存在**，而 `AuthLog` 一直在写（登录、CAS 换票、滑块、探针、
 * 解绑都有记录），全仓却只有测试读过它 —— 用户想知道「为什么又掉线了」
 * 只能靠 adb（见 `docs/DEFECTS.md` D8）。
 *
 * 日志本身已经脱敏（不写密码、不写 cookie 值、学号打码），所以「整份复制」
 * 是安全的：用户把那段文字发给开发者，比让他去装 adb 现实得多。
 */
internal fun diagnosticSection(
    diagnostic: DiagnosticUiState,
    nowMillis: Long,
    actions: SettingsActions,
): SettingsSectionUi {
    val rows = buildList {
        add(
            SettingsRowUi.Info(
                key = "diag-version",
                title = "版本",
                value = diagnostic.versionName.ifBlank { "未知" },
            ),
        )
        add(
            SettingsRowUi.Info(
                key = "diag-edu",
                title = "教务会话",
                value = if (diagnostic.eduSession) "已连接" else "未连接",
            ),
        )
        add(
            SettingsRowUi.Info(
                key = "diag-sso",
                title = "统一身份会话",
                value = if (diagnostic.ssoSession) "已连接" else "未连接",
            ),
        )
        add(
            SettingsRowUi.Info(
                key = "diag-creds",
                title = "本机凭证",
                // 只说「有没有」，不出现学号 —— 这一页很可能被截图发给别人
                value = when {
                    diagnostic.eduCredential && diagnostic.ssoCredential -> "两个都存了"
                    diagnostic.eduCredential -> "只存了教务"
                    diagnostic.ssoCredential -> "只存了统一身份"
                    else -> "都没存"
                },
            ),
        )
        /*
         * 自动重登频次：这一页存在的意义就是「不用 adb 也能回答为什么掉线」。
         * 次数摆在明面上，用户和开发者都能看出「今天已经登了 6 次」这种异常，
         * 而不是等学校那边把账号锁了才发现。
         */
        add(
            SettingsRowUi.Info(
                key = "diag-auto-login",
                title = "自动重登",
                subtitle = "成功 / 失败 / 总",
                value = "${diagnostic.autoLoginSuccess} / ${diagnostic.autoLoginFailure} / ${diagnostic.autoLoginTotal}",
            ),
        )
        add(
            SettingsRowUi.Action(
                key = "diag-view",
                title = "查看最近记录",
                subtitle = if (diagnostic.logLines == 0) "还没有记录" else null,
                value = if (diagnostic.logLines == 0) null else "${diagnostic.logLines} 行",
                onClick = actions::openDiagnosticLog,
            ),
        )
        add(
            SettingsRowUi.Action(
                key = "diag-copy",
                title = "复制全部日志",
                onClick = actions::copyDiagnosticLog,
            ),
        )
        if (diagnostic.logLines > 0) {
            add(
                SettingsRowUi.Action(
                    key = "diag-clear",
                    title = "清空日志",
                    destructive = true,
                    onClick = actions::clearDiagnosticLog,
                ),
            )
        }
    }
    return SettingsSectionUi(
        key = "diagnostic",
        header = "诊断",
        rows = rows,
    )
}

/* ---------------- 关于 ---------------- */

internal fun aboutSection(
    update: UpdateUiState,
    autoUpdateCheck: Boolean,
    versionName: String,
    actions: SettingsActions,
): SettingsSectionUi {
    val (title, subtitle) = when (update) {
        UpdateUiState.Idle -> "检查更新" to null
        UpdateUiState.Checking -> "正在检查…" to null
        UpdateUiState.UpToDate -> "已是最新版本" to null
        // 副标题保持简洁（≤ 14 字），完整更新说明放进弹出的更新确认弹层里
        is UpdateUiState.Available -> "有新版本 ${update.info.version}" to "点此重新检查"
        is UpdateUiState.Confirm -> "有新版本 ${update.info.version}" to "点此重新检查"
        is UpdateUiState.Downloading -> "正在下载 ${update.info.version}" to
            if (update.showDialog) {
                update.percent?.let { "已完成 $it%" } ?: "正在连接…"
            } else {
                // 后台下载：这一行就是唯一的进度入口，副标题必须说清「点回来能看」
                update.percent?.let { "后台下载 $it%" } ?: "后台下载中"
            }
        is UpdateUiState.Downloaded -> "下载完成" to "点此安装"
        // 下载失败和「检查更新失败」要分开：前者能重试，后者只能重新查
        is UpdateUiState.Failed -> if (update.info != null) {
            "下载失败" to "点此重试"
        } else {
            "检查更新" to update.message
        }
    }
    val rows = listOf(
        SettingsRowUi.Action(
            key = "about-update",
            title = title,
            subtitle = subtitle,
            value = versionName.ifBlank { null },
            onClick = {
                when (update) {
                    // 后台下载中点这一行 = 把进度弹层叫回来
                    is UpdateUiState.Downloading -> actions.downloadUpdate()
                    UpdateUiState.Checking -> Unit
                    // 下载完成后再点这一行就是安装
                    is UpdateUiState.Downloaded -> actions.installUpdate()
                    // 查到新版本（或弹层被收起）后点这一行，重新请求远端：
                    // 不能只重开上次的 info，否则 Release 更新日志或版本变了仍看到旧结果
                    is UpdateUiState.Available, is UpdateUiState.Confirm -> actions.checkUpdate()
                    // 下载失败：能重试就重试，检查更新的失败才重新查
                    is UpdateUiState.Failed ->
                        if (update.info != null) actions.downloadUpdate() else actions.checkUpdate()
                    UpdateUiState.Idle,
                    UpdateUiState.UpToDate,
                    -> actions.checkUpdate()
                }
            },
        ),
        SettingsRowUi.Toggle(
            key = "about-auto-update",
            title = "自动检查更新",
            subtitle = if (autoUpdateCheck) "有新版弹窗提醒" else "已关闭",
            checked = autoUpdateCheck,
            onChange = actions::setAutoUpdateCheck,
        ),
        SettingsRowUi.Action(
            key = "about-announcement",
            title = "查看公告",
            subtitle = "来自 GitHub 仓库",
            onClick = actions::openAnnouncement,
        ),
        SettingsRowUi.Action(
            key = "about-app",
            title = "洛理Lite",
            subtitle = "github.com/AshSuperHell/LitPeriscope",
            onClick = actions::openRepository,
        ),
        SettingsRowUi.Action(
            key = "about-devs",
            title = "开发者",
            value = "查看",
            onClick = actions::openDevelopers,
        ),
        SettingsRowUi.Action(
            key = "about-licenses",
            title = "开源许可",
            subtitle = "感谢这些项目",
            value = "${OPEN_SOURCE_LIBRARIES.size} 个",
            onClick = actions::openLicenses,
        ),
    )
    return SettingsSectionUi(key = "about", header = "关于", rows = rows)
}
