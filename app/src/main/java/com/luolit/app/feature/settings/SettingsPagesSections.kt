package com.luolit.app.feature.settings

import com.luolit.app.model.NavPage

/**
 * 「页面设置」：底部标签栏显示哪些页。
 *
 * 与「概览卡片」是两张不同的单：那个管首页先看什么，这个管底部有哪几个按钮。
 * 每页一行、只有显隐 —— 顺序固定，因为标签顺序跟着 [NavPage] 枚举走，
 * 调整顺序会让「点第三个标签」这类肌肉记忆失效，收益不值得。
 *
 * 概览与课表固定显示：标签栏最少要留两个能点的页面，否则用户连这一页都进不去
 * （设置是从页面右上角推入的）。关不掉的那两行开关置灰，副标题直接说「固定显示」，
 * 而不是让用户点一下没反应。
 */
internal fun pagesSection(
    layout: PageLayout,
    actions: SettingsActions,
): SettingsSectionUi {
    val rows = NavPage.entries.map { page ->
        SettingsRowUi.Toggle(
            key = "pages-${page.key}",
            title = page.label,
            subtitle = if (page.canHide) null else "固定显示",
            checked = layout.isVisible(page),
            // 关不掉的行给 null：MochiSwitch 会置灰，读屏也不会假装可点
            onChange = if (page.canHide) {
                { visible -> actions.setPageVisible(page, visible) }
            } else {
                null
            },
        )
    }
    return SettingsSectionUi(
        key = "pages",
        header = "页面设置",
        rows = rows + SettingsRowUi.Action(
            key = "pages-reset",
            title = "全部显示",
            onClick = actions::resetPages,
        ),
        footer = "关掉的页面不再出现在底部标签栏，随时可以在这里打开。",
    )
}
