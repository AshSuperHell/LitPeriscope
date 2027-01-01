package com.openlit.litkoi.feature.settings

import com.openlit.litkoi.model.NavPage

//概览与课表固定显示：标签栏最少要留两个能点的页面，否则用户连这一页都进不去 （设置是从页面右上角推入的）。
//关不掉的那两行开关置灰，副标题直接说「固定显示」，而不是让用户点一下没反应。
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
