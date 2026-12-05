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
 * 「自动登录」：只有两个开关，教务一个、统一身份一个。
 *
 * ## 为什么不再有「保存凭证 / 清除凭证」两行
 *
 * 这一组一度是「凭证存没存 + 清除 + 开关」六行，用户真正要知道的只有一句：
 * **下次还要不要我输密码**。所以一个账号只给一个开关：
 *  - 开 = 掉线了用本机存的密码自动重登；
 *  - 关 = 不再自动重登，**已存的密码不动** —— 关开关只是停手，
 *    想彻底忘掉密码走下面的「退出账户」，两件事不能合成一个动作。
 *
 * 第一次登录时登录页默认勾选「记住账号密码」，登录页会把开关置开；
 * 所以开箱就是「登一次，以后不用再输」。
 *
 * 开着却没有密码（新装、或刚被关掉又打开）时，拨开当场弹凭证输入 ——
 * 否则拨了等于空转，正是本仓库最忌讳的「静默失效」。
 *
 * ## 这两组为什么必须存在
 *
 * 保活探针能续住「子站会话 2 小时闲置」，但统一身份的 `TGC` 有 **8 小时绝对
 * 上限**，换票延长不了；教务那边 cookie 被服务端判掉也是同理。隔天打开必然
 * 失效，那时只有自动重登能救 —— 而它的前提是「本机存过账号密码」。
 *
 * ## 文案
 *
 * 副标题只说状态（未保存凭证 / 动态码拦截 / 上次保存失败的原因），不写解释。
 * 超过约 13 个汉字就会折行，把同组行高撑得参差不齐。
 */
internal fun autoLoginSection(
    account: SettingsUiState.AccountUi,
    actions: SettingsActions,
): SettingsSectionUi {
    val rows = buildList {
        add(
            SettingsRowUi.Toggle(
                key = "account-edu-auto",
                title = "教务自动登录",
                // 密码错了要说：否则用户以为下次能自己登，其实一登就失败
                subtitle = when {
                    !account.edu.error.isNullOrBlank() -> account.edu.error
                    account.edu.autoLogin && !account.edu.enabled -> "未保存凭证"
                    else -> null
                },
                checked = account.edu.autoLogin,
                onChange = { on ->
                    actions.setEduAutoLogin(on)
                    if (on && !account.edu.enabled) actions.openEduCredentialEditor()
                },
            ),
        )
        // 上次保存失败（密码错、验证码没过）时给一条重新填的出口：
        // 开关已经拨开了，再拨一次不会触发 on-change，没有这行就只能干看着错误。
        if (!account.edu.error.isNullOrBlank()) {
            add(
                SettingsRowUi.Action(
                    key = "account-edu-fix",
                    title = "重新填写密码",
                    onClick = actions::openEduCredentialEditor,
                ),
            )
        }
        add(
            SettingsRowUi.Toggle(
                key = "account-sso-auto",
                title = "统一身份自动登录",
                subtitle = when {
                    // 被动态码挡住时必须说出来，否则「开着」会被读成一切正常
                    account.sso.autoLogin && account.sso.blockedReason.isNotBlank() ->
                        "动态码拦截，需手动登录"
                    account.sso.autoLogin && !account.sso.enabled -> "未保存凭证"
                    else -> null
                },
                checked = account.sso.autoLogin,
                onChange = { on ->
                    actions.setSsoAutoLogin(on)
                    if (on && !account.sso.enabled) actions.openSsoCredentialEditor()
                },
            ),
        )
        if (!account.sso.error.isNullOrBlank()) {
            add(
                SettingsRowUi.Action(
                    key = "account-sso-fix",
                    title = "重新填写密码",
                    onClick = actions::openSsoCredentialEditor,
                ),
            )
        }
        // 被动态码挡住时给一个「再试一次」。
        //
        // 熔断是永久的（`canAttempt` 看到 blockedReason 非空就返回 false），
        // 而界面上原来只有一句「需手动登一次」，没有任何按钮能替他做这件事。
        // 用户只能等下次自己撞上，或者重新存一遍凭证 —— 后者要求他记得密码。
        // 这是故障时的出口，不是配置项，所以只在被挡住时出现。
        if (account.sso.enabled && account.sso.blockedReason.isNotBlank()) {
            add(
                SettingsRowUi.Action(
                    key = "account-sso-retry",
                    title = if (account.sso.testBusy) "正在重试…" else "立即重试自动登录",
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
    )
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
