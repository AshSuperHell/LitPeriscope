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

internal fun refreshFooter(refresh: RefreshUiState): String? =
    if (refresh.eduOn || refresh.cardOn) "仅应用运行时生效" else null

internal fun davSection(
    dav: DavUiState,
    actions: SettingsActions,
): SettingsSectionUi {
    val rows = buildList {
        // 上一次操作的结果放最上面：上传成功 / 云端没有文件 / 密码没存上都要看得见。
        // 这一块以前只写 `DavUiState.message`、界面上没有任何一行渲染它 ——
        // 点了「从网盘取回」什么都不显示，看起来就是没反应。
        dav.message?.takeIf { it.isNotBlank() }?.let { info ->
            add(
                SettingsRowUi.Info(
                    key = if (dav.messageOk) "dav-message-ok" else "dav-message-err",
                    title = info,
                ),
            )
        }
        /*
         * 进行中也单独占一行。
         *
         * 以前是把 `busyLabel` 塞进「测试连接」那一行的标题里，于是点「网盘数据」时
         * 界面上会出现一行「正在读取网盘…」配着「可用」——既看不出是哪个操作在跑，
         * 也看不出「可用」是上一次测试的旧结果（真机截图就是这么误导的）。
         */
        if (dav.busy) {
            add(
                SettingsRowUi.Info(
                    key = "dav-busy",
                    title = dav.busyLabel.ifBlank { "处理中…" },
                ),
            )
        }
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
        /*
         * 同步内容：三类数据现在**永远全同步**，不再有勾选。
         *
         * 勾选当年是为了「只要课表、不要设置」这种诉求，但它带来一个更糟的问题：
         * 没勾的项在两台设备上会越走越远，而界面上又看不出「这一项没同步」。
         * 现在改成三类都传、各自判断，用户只需要关心「自动同步」一个开关。
         */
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
                key = "dav-overwrite",
                title = "上传本机",
                subtitle = "不比对，直接覆盖",
                onClick = actions::davOverwriteCloud,
            ),
        )
    }
    val footer = when {
        dav.pendingPrefs != null -> "设置存在差异，请在上方选择。"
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
