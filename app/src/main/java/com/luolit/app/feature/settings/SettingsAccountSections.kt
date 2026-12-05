package com.luolit.app.feature.settings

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
        // 两个账户分开列：它们各自单独过期，合成一句「已登录」会掩盖余额是旧的
        add(
            SettingsRowUi.Info(
                key = "account-edu",
                title = "教务账户",
                value = when {
                    account.eduLoggedIn -> "已登录"
                    account.expired -> "登录已失效"
                    else -> "未登录"
                },
            ),
        )
        // 统一身份这一行**必须是可点的**。
        //
        // 校园卡走的是学校统一身份认证（带验证码与设备指纹），只能用
        // `CardLoginActivity` 的 WebView 人工登一次。原来这里是一行纯展示的
        // `Info`，界面上说得清「未登录」，却没有任何入口能打开那个登录页 ——
        // 于是余额卡一直红着「登录已失效」，用户点遍整个应用也治不好。
        add(
            SettingsRowUi.Action(
                key = "account-card",
                title = "统一身份",
                subtitle = when {
                    account.cardLoggedIn -> "校园卡、电费与澡堂都靠它"
                    account.cardExpired -> "已失效，重新绑定后余额与电费才会更新"
                    else -> "还没绑定，余额与电费读不到"
                },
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
        // 解绑只在「绑过」或「绑过但失效」时出现：从没绑过的人不需要这一行。
        //
        // 它一直不存在 —— `CampusCoordinator.unbind()` 写好了、能跑，零调用。
        // 于是用户绑过一次之后唯一的出路是「完全退出」，那会把网盘配置与提醒一起清掉，
        // 代价远大于「我只是不想再用校园卡了」（见 `docs/DEFECTS.md` D4）。
        if (account.cardLoggedIn || account.cardExpired) {
            add(
                SettingsRowUi.Action(
                    key = "account-card-unbind",
                    title = "解绑校园卡",
                    subtitle = "清掉余额、电费与统一身份凭证",
                    destructive = true,
                    onClick = actions::unbindCard,
                ),
            )
        }
        add(
            SettingsRowUi.Action(
                key = "account-login",
                title = if (account.anyLoggedIn) "重新登录" else "登录",
                subtitle = if (account.expired && !account.eduLoggedIn) {
                    "登录已失效，重新登录后余额与课表才会更新"
                } else {
                    null
                },
                onClick = actions::requestLogin,
            ),
        )
    }
    return SettingsSectionUi(key = "account", header = "账户", rows = rows)
}

/**
 * 「自动登录」：两套账号密码 + 两个开关，各三行。
 *
 * 为什么单独成组，不塞进账户组：账户组回答的是「我是谁、现在活着吗」，
 * 这里回答的是「掉线了怎么办」。混在一起时长这样（真机实测）：教务账户、
 * 教务凭证、教务开关、清除教务、统一身份、上次同步、统一身份凭证…——
 * 两个账户的登录状态被六行配置隔开，扫一眼根本看不出余额是不是旧的。
 *
 * ## 这两组为什么必须存在
 *
 * 保活探针能续住「子站会话 2 小时闲置」，但统一身份的 `TGC` 有 **8 小时绝对
 * 上限**，换票延长不了；教务那边 cookie 被服务端判掉也是同理。隔天打开必然
 * 失效，那时只有自动重登能救 —— 而它的前提是「本机存过账号密码」。
 *
 * 在此之前，`SsoController.save` / `setAutoLogin` 与 `EduAuthController.saveAuto`
 * / `disableAuto` 全部零调用（只到 `TaskViewModel` 就断了），于是：统一身份那
 * 1285 行（自动重登 + 滑块求解）永远不执行；教务更糟 —— 它是「有凭证就静默重登」，
 * **连关都关不掉**，用户唯一的办法是回登录页取消那个默认勾选的「记住账号密码」。
 *
 * ## 文案字数
 *
 * 副标题在 1440px 的真机上大约 13 个汉字就折行，而 `MochiListRow` 的副标题折行
 * 后会独占一行、把已有两行的行再撑高（实测「只在会话失效时重登，平时不动」被切成
 * 「…平时不」+「动」）。这类话只留最必要的半句，细节靠下面那行 footer 讲。
 */
internal fun autoLoginSection(
    account: SettingsUiState.AccountUi,
    actions: SettingsActions,
): SettingsSectionUi {
    // 有凭证的账户数量 —— footer 用来说「现在到底谁会自己登回来」。
    // 没有开关，所以这一句话就是全部的控制面板：存了就是会，没存就是不会。
    val stored = listOf(account.edu, account.sso).count { it.enabled }
    val rows = buildList {
        /* 教务 */
        add(
            SettingsRowUi.Action(
                key = "account-edu-save",
                title = if (account.edu.enabled) "教务凭证" else "保存教务凭证",
                subtitle = if (account.edu.enabled) "掉线时会自动重登" else "存下后隔天免输密码",
                value = if (account.edu.enabled) "已保存" else "未保存",
                onClick = actions::openEduCredentialEditor,
            ),
        )
        if (account.edu.enabled) {
            add(
                SettingsRowUi.Action(
                    key = "account-edu-clear",
                    title = "清除教务凭证",
                    subtitle = "清除后掉线就要重新输密码",
                    onClick = actions::clearEduCredentials,
                ),
            )
        }
        account.edu.error?.takeIf { it.isNotBlank() }?.let { message ->
            add(SettingsRowUi.Info(key = "account-edu-error", title = message))
        }

        /* 统一身份 */
        add(
            SettingsRowUi.Action(
                key = "account-sso-save",
                title = if (account.sso.enabled) "统一身份凭证" else "保存统一身份凭证",
                subtitle = when {
                    !account.sso.enabled -> "存下后隔天免输密码"
                    // 「开着但当前不生效」必须说出来，否则用户以为它会自己恢复
                    account.sso.blockedReason.isNotBlank() -> "被动态码挡住，需手动登一次"
                    else -> "掉线时会自动过滑块重登"
                },
                value = if (account.sso.enabled) "已保存" else "未保存",
                onClick = actions::openSsoCredentialEditor,
            ),
        )
        if (account.sso.enabled) {
            add(
                SettingsRowUi.Action(
                    key = "account-sso-clear",
                    title = "清除统一身份凭证",
                    subtitle = "清除后掉线就要手动重登",
                    onClick = actions::clearSsoCredentials,
                ),
            )
        }
        account.sso.error?.takeIf { it.isNotBlank() }?.let { message ->
            add(SettingsRowUi.Info(key = "account-sso-error", title = message))
        }
        // 被动态码挡住时给一个「再试一次」。
        //
        // 熔断是永久的（`canAttempt` 看到 blockedReason 非空就返回 false），
        // 而界面上原来只有一句「需手动登一次」，没有任何按钮能替他做这件事。
        // 用户只能等下次自己撞上，或者重新存一遍凭证 —— 后者要求他记得密码。
        if (account.sso.enabled && account.sso.blockedReason.isNotBlank()) {
            add(
                SettingsRowUi.Action(
                    key = "account-sso-retry",
                    title = if (account.sso.testBusy) "正在重试…" else "立即重试自动登录",
                    subtitle = "重新过一遍滑块，成了就恢复",
                    onClick = actions::retrySsoAutoLogin,
                ),
            )
        }
        account.sso.testMessage?.takeIf { it.isNotBlank() }?.let { message ->
            add(SettingsRowUi.Info(key = "account-sso-test", title = message))
        }
    }
    return SettingsSectionUi(
        key = "auto-login",
        header = "自动登录",
        rows = rows,
        footer = when {
            stored == 0 -> "存下账号密码后，隔天打开不必重新登录。密码加密存在本机，不上传、不写进网盘同步包。"
            account.sso.blockedReason.isNotBlank() ->
                "统一身份被企业微信动态码挡住了，自动重登已停手。手动登一次或重新保存凭证即可恢复。"
            else -> "两个账户掉线时都会自己登回来，平时不打扰。"
        },
    )
}

/**
 * 退出相关单独一组、放在最底下：它是破坏性操作，不该跟日常开关混在一起。
 *
 * 两种退出的区别要在副标题里写清楚 —— 「退出登录」保留缓存，仍然能看课表；
 * 「完全退出」连本地数据和网盘配置一起清，回到刚装好的样子。用户分不清这两个
 * 就会选错：以为只是退出账号，结果数据没了。
 */
internal fun signOutSection(
    account: SettingsUiState.AccountUi,
    actions: SettingsActions,
): SettingsSectionUi? {
    if (!account.anyLoggedIn && !account.readOnly) return null
    val rows = buildList {
        add(
            SettingsRowUi.Action(
                key = "signout-account",
                title = "退出登录",
                subtitle = "保留本机缓存，仍可浏览课表；网盘配置也留着",
                onClick = actions::logout,
            ),
        )
        add(
            SettingsRowUi.Action(
                key = "signout-all",
                title = "完全退出",
                subtitle = "同时清空本地数据与网盘配置，回到刚装好的样子",
                destructive = true,
                onClick = actions::fullLogout,
            ),
        )
    }
    return SettingsSectionUi(key = "signout", header = null, rows = rows)
}
