package com.luolit.app.feature.settings

import com.luolit.app.model.DavUiState
import com.luolit.app.model.RefreshUiState

/** 设置页的自动刷新与网盘同步两组。入口仍由 `SettingsMapper` 组装。 */

/**
 * 后台定时刷新：教务、校园卡各一套开关 + 间隔。
 *
 * **这一组曾经整组不存在。** `AutoRefreshScheduler` 一直在跑一个 60 秒循环，
 * 但拨开它的唯一入口是旧 Web 界面的 `WebBridge`，Web 界面删除后没人补，
 * 于是到期判定里的 `enabled` 恒为假，刷新从来没跑过
 * （见 `docs/DEFECTS.md` D1）。所以这里的重点不是「加两个开关」，
 * 而是**让这条链有第二个、也是唯一的消费方**。
 *
 * 与「提醒」组分开：这组不发通知、不要任何系统权限，只是静默地把数据更新。
 * 混进提醒组会让「还差通知权限」那句话变成假话。
 *
 * 默认关着 —— 这与刚撤掉的「自动重登开关」不是同一条判据：
 * 自动重登的判据是「本机有没有凭证」（用户不需要学）；
 * 定时刷新的代价是真实的（后台请求、耗电、可能撞上教务风控），
 * **这个代价必须由用户知情地选择**，所以它就该是一个显式的开关。
 */
internal fun refreshSection(
    refresh: RefreshUiState,
    actions: SettingsActions,
): SettingsSectionUi {
    val rows = buildList {
        add(
            SettingsRowUi.Toggle(
                key = "refresh-edu",
                title = "教务数据",
                subtitle = "课表、考试、成绩",
                checked = refresh.eduOn,
                onChange = actions::setEduRefreshOn,
            ),
        )
        // 间隔只在开着的时候出现：关着时给一个能改的间隔，会让人以为改完就生效了
        if (refresh.eduOn) {
            add(
                SettingsRowUi.Choice(
                    key = "refresh-edu-interval",
                    title = "教务刷新间隔",
                    value = RefreshUiState.label(refresh.eduMinutes),
                    options = RefreshUiState.INTERVALS.map { minutes ->
                        SettingsRowUi.Choice.Option(
                            label = RefreshUiState.label(minutes),
                            selected = minutes == refresh.eduMinutes,
                            onSelect = { actions.setEduRefreshMinutes(minutes) },
                        )
                    },
                ),
            )
        }
        add(
            SettingsRowUi.Toggle(
                key = "refresh-card",
                title = "校园卡余额",
                subtitle = "余额与寝室电费",
                checked = refresh.cardOn,
                onChange = actions::setCardRefreshOn,
            ),
        )
        if (refresh.cardOn) {
            add(
                SettingsRowUi.Choice(
                    key = "refresh-card-interval",
                    title = "校园卡刷新间隔",
                    value = RefreshUiState.label(refresh.cardMinutes),
                    options = RefreshUiState.INTERVALS.map { minutes ->
                        SettingsRowUi.Choice.Option(
                            label = RefreshUiState.label(minutes),
                            selected = minutes == refresh.cardMinutes,
                            onSelect = { actions.setCardRefreshMinutes(minutes) },
                        )
                    },
                ),
            )
        }
    }
    return SettingsSectionUi(
        key = "refresh",
        header = "自动刷新",
        rows = rows,
        footer = refreshFooter(refresh),
    )
}

private fun refreshFooter(refresh: RefreshUiState): String = when {
    !refresh.eduOn && !refresh.cardOn ->
        "打开后不用手动下拉，数据会自己更新。"
    // 别把「只在应用运行时」藏起来：这是它和「后台保活」最大的差别，
    // 用户很容易以为开了就能关屏一直刷
    else ->
        "只在应用运行时生效。手动下拉刷新不受影响。"
}

internal fun davSection(
    dav: DavUiState,
    actions: SettingsActions,
): SettingsSectionUi {
    val rows = buildList {
        // 配置入口放在最前：没配好之前，下面那些同步按钮点了也只会报错
        add(
            SettingsRowUi.Action(
                key = "dav-config",
                title = "服务器与账号",
                subtitle = if (dav.configured) null else "还没填完整，填好后才能同步",
                value = if (dav.configured) dav.user else "未配置",
                onClick = actions::openDavEditor,
            ),
        )
        add(
            SettingsRowUi.Action(
                key = "dav-test",
                title = when {
                    dav.busy -> dav.busyLabel.ifBlank { "处理中…" }
                    else -> "测试连接"
                },
                subtitle = dav.message,
                value = when (dav.tested) {
                    true -> "可用"
                    false -> "不可用"
                    null -> null
                },
                onClick = actions::davTest,
            ),
        )
        add(
            SettingsRowUi.Toggle(
                key = "dav-auto-upload",
                title = "自动上传",
                subtitle = "数据变化后推一份到网盘",
                checked = dav.autoUpload,
                onChange = actions::setDavAutoUpload,
            ),
        )
        add(
            SettingsRowUi.Toggle(
                key = "dav-auto-download",
                title = "刷新失败时用网盘兜底",
                subtitle = "教务连不上时读云端那份",
                checked = dav.autoDownload,
                onChange = actions::setDavAutoDownload,
            ),
        )
        add(
            SettingsRowUi.Action(
                key = "dav-upload",
                title = "立即上传",
                value = if (dav.lastAt > 0L) SettingsMapper.syncTimeLabel(dav.lastAt, System.currentTimeMillis()) else null,
                onClick = actions::davUpload,
            ),
        )
        add(
            SettingsRowUi.Action(
                key = "dav-download",
                title = "从网盘取回",
                // 不说「要确认才会覆盖」了：本机没有可覆盖的数据时会直接导入，
                // 那句话在那种情况下是假的（详见 DEFECTS D15）。
                subtitle = "把云端那份取回本机",
                onClick = actions::davDownload,
            ),
        )
    }
    val footer = when {
        dav.pendingImport != null -> "云端那份已下载，确认后才会覆盖本机数据与设置。"
        !dav.configured -> "还没填服务器与账号密码，填好后才能同步。"
        else -> "密码加密存在本机，不会明文出现在同步包里。"
    }
    return SettingsSectionUi(
        key = "dav",
        header = "网盘同步",
        rows = rows,
        footer = footer,
    )
}
