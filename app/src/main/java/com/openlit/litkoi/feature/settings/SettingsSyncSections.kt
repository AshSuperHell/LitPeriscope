package com.openlit.litkoi.feature.settings

import com.openlit.litkoi.model.DavUiState
import com.openlit.litkoi.model.RefreshUiState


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

internal fun refreshFooter(refresh: RefreshUiState): String? =
    if (refresh.eduOn || refresh.cardOn) "仅应用运行时生效" else null

internal fun davSection(
    dav: DavUiState,
    actions: SettingsActions,
): SettingsSectionUi {
    val rows = buildList {
        //点了「从网盘取回」什么都不显示，看起来就是没反应。
        dav.message?.takeIf { it.isNotBlank() }?.let { info ->
            add(
                SettingsRowUi.Info(
                    key = if (dav.messageOk) "dav-message-ok" else "dav-message-err",
                    title = info,
                ),
            )
        }
        if (dav.busy) {
            add(
                SettingsRowUi.Info(
                    key = "dav-busy",
                    title = dav.busyLabel.ifBlank { "处理中…" },
                ),
            )
        }
        add(
            SettingsRowUi.Action(
                key = "dav-config",
                title = "服务器与账号",
                onClick = actions::openDavEditor,
            ),
        )
        add(
            SettingsRowUi.Action(
                key = "dav-test",
                title = "测试连接",
                value = when {
                    dav.busy -> null
                    dav.tested == true -> "可用"
                    dav.tested == false -> "不可用"
                    else -> null
                },
                onClick = actions::davTest,
            ),
        )
        add(
            SettingsRowUi.Toggle(
                key = "dav-auto-upload",
                title = "自动同步",
                subtitle = if (dav.autoUpload) "刷新与改考试时" else "仅手动",
                checked = dav.autoUpload,
                onChange = actions::setDavAutoUpload,
            ),
        )
        add(
            SettingsRowUi.Info(
                key = "dav-scope-all",
                title = "同步内容",
                subtitle = "考试 · 课程表 · 设置",
            ),
        )
        add(
            SettingsRowUi.Action(
                key = "dav-stats",
                title = "网盘数据",
                subtitle = "查看云端内容",
                onClick = actions::inspectRemote,
            ),
        )
        add(
            SettingsRowUi.Action(
                key = "dav-sync",
                title = "立即同步",
                subtitle = "逐条合并本机与网盘",
                onClick = actions::davSync,
            ),
        )
    }
    return SettingsSectionUi(
        key = "dav",
        header = null,
        rows = rows,
    )
}
