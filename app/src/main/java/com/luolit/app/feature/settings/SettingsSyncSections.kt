package com.luolit.app.feature.settings

import com.luolit.app.core.data.sync.SyncItem
import com.luolit.app.model.DavUiState
import com.luolit.app.model.RefreshUiState

/** 设置页的自动刷新与网盘同步两组。入口仍由 `SettingsMapper` 组装。 */

/** 同步内容的勾选项与显示名。顺序即界面顺序。 */
internal val SYNC_ITEMS = listOf(
    SyncItem.SNAPSHOT to "课表与成绩",
    SyncItem.EXAMS to "手动考试",
    SyncItem.CARD to "校园卡余额",
    SyncItem.POWER to "寝室电费",
    SyncItem.BATH to "澡堂记录",
    SyncItem.CHECKIN to "查寝状态",
    SyncItem.PREFS to "外观与设置",
)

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

internal fun refreshFooter(refresh: RefreshUiState): String? =
    if (refresh.eduOn || refresh.cardOn) "仅应用运行时生效" else null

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
                onClick = actions::openDavEditor,
            ),
        )
        add(
            SettingsRowUi.Action(
                key = "dav-test",
                title = if (dav.busy) dav.busyLabel.ifBlank { "处理中…" } else "测试连接",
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
                checked = dav.autoUpload,
                onChange = actions::setDavAutoUpload,
            ),
        )
        add(
            SettingsRowUi.Toggle(
                key = "dav-auto-download",
                title = "刷新失败时读云端",
                checked = dav.autoDownload,
                onChange = actions::setDavAutoDownload,
            ),
        )
        /*
         * 同步内容：上传与取回都只处理勾选的项。
         * 以前是整包同步，「只想要课表」的人会连设置一起被覆盖，
         * 「只想要设置」的人又会把课表冲掉。
         *
         * 七项全铺开会把这一页撑长一倍，所以收成一行，点开才展开明细。
         */
        add(
            SettingsRowUi.Action(
                key = "dav-scope",
                title = "同步内容",
                value = if (dav.scope.size >= SYNC_ITEMS.size) {
                    "全部"
                } else {
                    "${dav.scope.size} / ${SYNC_ITEMS.size} 项"
                },
                onClick = actions::toggleDavScopeExpanded,
            ),
        )
        if (dav.scopeExpanded) {
            SYNC_ITEMS.forEach { (item, title) ->
                add(
                    SettingsRowUi.Toggle(
                        key = "dav-scope-${item.key}",
                        title = title,
                        checked = item in dav.scope,
                        onChange = { on -> actions.setSyncItem(item, on) },
                    ),
                )
            }
        }
        add(
            SettingsRowUi.Action(
                key = "dav-stats",
                title = "网盘数据",
                subtitle = "查看云端各类型数据条数",
                onClick = actions::inspectRemote,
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
                onClick = actions::davDownload,
            ),
        )
    }
    val footer = when {
        dav.pendingConflict != null -> "云端被别的设备改过，自动上传已暂停：在上面的弹层里选一份。"
        dav.pendingImport != null -> "同步包已下载，确认后将覆盖本机数据与设置。"
        // 一个都没勾时说出来：否则「上传」按钮点了只会提示失败，看不出是勾选的问题
        dav.scope.isEmpty() -> "一个都没勾选，上传与取回都不会处理任何内容。"
        else -> null
    }
    return SettingsSectionUi(
        key = "dav",
        // 页面标题已经写着 WebDAV 配置，组头再写一遍是重复
        header = null,
        rows = rows,
        footer = footer,
    )
}
