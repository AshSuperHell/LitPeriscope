package com.luolit.app.feature.settings

import com.luolit.app.model.NotifyUiState

/**
 * 设置页的账户相关分组：账户、自动登录、退出。
 *
 * 单独拆文件是为了让「加一行账户设置」不用在千行文件里找位置；
 * 入口仍由 `SettingsMapper` 组装，页面与测试的调用方式不变。
 */


internal fun accountSection(
    account: SettingsUiState.AccountUi,
    nowMillis: Long,
    actions: SettingsActions,
): SettingsSectionUi {
    val who = when {
        account.name.isNotBlank() && account.id.isNotBlank() -> "${account.name} · ${account.id}"
        account.name.isNotBlank() -> account.name
        account.id.isNotBlank() -> account.id
        else -> ""
    }
    val rows = buildList {
        if (who.isNotBlank()) {
            add(SettingsRowUi.Info(key = "account-who", title = who))
        }
        // 两个账户分开列：它们各自单独过期，合成一句「已登录」会掩盖余额是旧的。
        // **两行都可点**：点教务账户去登录页，点统一身份认证去绑卡页。
        // 只展示不能点的那一版，用户知道「失效了」却没有任何入口能修好。
        add(
            SettingsRowUi.Action(
                key = "account-edu",
                title = "教务账户",
                value = when {
                    account.eduLoggedIn -> "已登录"
                    account.expired -> "登录已失效"
                    else -> "未登录"
                },
                onClick = actions::requestLogin,
            ),
        )
        // 校园卡走的就是统一身份认证，所以这里只列一个「统一身份认证」，
        // 不再单列「校园卡」或「解绑校园卡」—— 退出统一身份认证时那几块数据
        // 本来就会一起清（见底部 signout-sso）。
        add(
            SettingsRowUi.Action(
                key = "account-card",
                title = "统一身份认证",
                value = when {
                    account.cardLoggedIn -> "已绑定"
                    account.cardExpired -> "已失效"
                    else -> "未绑定"
                },
                onClick = actions::bindCard,
            ),
        )
        account.lastSyncAt.takeIf { it > 0L }?.let { at ->
            add(
                SettingsRowUi.Info(
                    key = "account-last-sync",
                    title = "上次读到数据",
                    value = SettingsMapper.syncTimeLabel(at, nowMillis),
                ),
            )
        }
    }
    return SettingsSectionUi(key = "account", header = "账户", rows = rows)
}

/**
 * 自动登录故障恢复区。
 *
 * 自动登录功能默认随登录自动保存凭证并在掉线时静默生效，
 * 设置页不再展示「教务自动登录 / 统一身份自动登录」两个前端开关标识（防误触）。
 * 仅当统一身份被企业微信动态码等风控熔断、或刚执行过重试诊断时，
 * 才显示本分组提供「立即重试自动登录」与结果提示；正常状态下不占位。
 */
internal fun autoLoginSection(
    account: SettingsUiState.AccountUi,
    actions: SettingsActions,
): SettingsSectionUi? {
    val rows = buildList {
        if (account.sso.enabled && account.sso.blockedReason.isNotBlank()) {
            add(
                SettingsRowUi.Action(
                    key = "account-sso-retry",
                    title = if (account.sso.testBusy) "正在重试…" else "立即重试自动登录",
                    subtitle = "动态码拦截，需重试或重登",
                    onClick = actions::retrySsoAutoLogin,
                ),
            )
        }
        account.sso.testMessage?.takeIf { it.isNotBlank() }?.let { message ->
            add(SettingsRowUi.Info(key = "account-sso-test", title = message))
        }
    }
    if (rows.isEmpty()) return null
    return SettingsSectionUi(
        key = "auto-login",
        header = "自动登录恢复",
        rows = rows,
    )
}

/**
 * 后台保活：续期教务与统一身份子站会话，不发通知，所以放在账户页而不是提醒页。
 * 权限缺口仍逐项列出 —— 开关开着但系统不放行，是最难排查的「看起来正常」。
 */
internal fun keepAliveSection(
    notify: NotifyUiState,
    actions: SettingsActions,
): SettingsSectionUi {
    val rows = buildList {
        add(
            SettingsRowUi.Toggle(
                key = "keepalive-toggle",
                title = "后台会话保活",
                subtitle = "每 15 分钟续一次会话",
                checked = notify.keepAliveOn,
                onChange = actions::setKeepAlive,
            ),
        )
        add(
            SettingsRowUi.Action(
                key = "keepalive-probe",
                title = if (notify.probeBusy) "正在检查…" else "立刻检查一次会话",
                subtitle = if (notify.keepAliveLastAt > 0L) {
                    "上次 ${clockOf(notify.keepAliveLastAt)}"
                } else {
                    null
                },
                onClick = actions::runProbeNow,
            ),
        )
        if (notify.keepAliveOn) {
            add(
                SettingsRowUi.Action(
                    key = "keepalive-background",
                    title = "允许无限制后台运行",
                    subtitle = "后台耗电管理里选允许",
                    onClick = actions::openBackgroundPowerSettings,
                ),
            )
            if (!notify.ignoringBatteryOptimizations) {
                add(
                    SettingsRowUi.Action(
                        key = "keepalive-battery",
                        title = "加入电池优化白名单",
                        onClick = actions::openBatterySettings,
                    ),
                )
            }
            if (!notify.exactAlarmAllowed) {
                add(
                    SettingsRowUi.Action(
                        key = "keepalive-alarm",
                        title = "允许精确闹钟",
                        onClick = actions::openExactAlarmSettings,
                    ),
                )
            }
        }
    }
    val missing = buildList {
        if (!notify.ignoringBatteryOptimizations) add("电池优化白名单")
        if (!notify.exactAlarmAllowed) add("精确闹钟")
    }
    val footer = when {
        !notify.keepAliveOn -> null
        missing.isEmpty() -> "系统限制都已放开，保活能按时续会话。"
        else -> "还差${missing.joinToString("、")}，保活可能被系统清掉。点上面的行可以直接去改。"
    }
    return SettingsSectionUi(key = "keepalive", header = "后台保活", rows = rows, footer = footer)
}

/**
 * 底部退出区：**一个账号一行**，再加一行完全退出。
 *
 * 以前这里只有一行「退出登录」，一点把两个账号一起退了 —— 用户想只退教务
 * （留着校园卡）或者只退统一身份时没有出口。两套账号本来就是分开登录的
 * （教务走登录页、统一身份走 `CardLoginActivity`），退出也该能分开。
 *
 * 行只在对应账号确实存在时出现：没绑卡却摆一行「退出统一身份」，
 * 点了什么都不会发生。完全退出一行永远在 —— 它是唯一能把这个 App 恢复成
 * 初始状态的地方。
 */
internal fun signOutSection(
    account: SettingsUiState.AccountUi,
    actions: SettingsActions,
): SettingsSectionUi? {
    val eduActive = account.eduLoggedIn || account.expired || account.readOnly || account.edu.enabled
    val ssoActive = account.cardLoggedIn || account.cardExpired || account.sso.enabled
    if (!eduActive && !ssoActive) return null
    val rows = buildList {
        if (eduActive) {
            add(
                SettingsRowUi.Action(
                    key = "signout-edu",
                    title = "退出并清除教务账户",
                    onClick = actions::logoutEdu,
                ),
            )
        }
        if (ssoActive) {
            add(
                SettingsRowUi.Action(
                    key = "signout-sso",
                    title = "退出并清除统一身份认证",
                    onClick = actions::logoutSso,
                ),
            )
        }
        add(
            SettingsRowUi.Action(
                key = "signout-all",
                title = "完全退出",
                destructive = true,
                onClick = actions::fullLogout,
            ),
        )
    }
    return SettingsSectionUi(key = "signout", header = null, rows = rows)
}
