package com.openlit.litkoi.feature.settings

import com.openlit.litkoi.feature.overview.OverviewLayout
import com.openlit.litkoi.model.AppearanceUiState
import com.openlit.litkoi.model.LauncherIcon
import com.openlit.litkoi.model.NameMode
import com.openlit.litkoi.model.ThemeMode
import com.openlit.litkoi.model.ThemeSeed


internal fun appearanceSection(
    appearance: AppearanceUiState,
    actions: SettingsActions,
): SettingsSectionUi {
    val rows = buildList {
        add(
            SettingsRowUi.Choice(
                key = "appearance-theme",
                title = "深浅模式",
                value = appearance.themeMode.label,
                options = ThemeMode.entries.map { mode ->
                    SettingsRowUi.Choice.Option(
                        label = mode.label,
                        selected = appearance.themeMode == mode,
                        onSelect = { actions.setThemeMode(mode) },
                    )
                },
            ),
        )
        add(
            SettingsRowUi.Choice(
                key = "appearance-seed",
                title = "主题色",
                value = if (appearance.dynamicColor) {
                    "跟随壁纸"
                } else {
                    ThemeSeed.of(appearance.themeSeed).label
                },
                options = ThemeSeed.entries.map { seed ->
                    SettingsRowUi.Choice.Option(
                        label = seed.label,
                        selected = !appearance.dynamicColor &&
                            ThemeSeed.of(appearance.themeSeed) == seed,
                        onSelect = { actions.setThemeSeed(seed.argb) },
                    )
                },
            ),
        )
        add(
            SettingsRowUi.Toggle(
                key = "appearance-dynamic",
                title = "跟随壁纸取色",
                subtitle = if (appearance.dynamicColor) null else ThemeSeed.of(appearance.themeSeed).label,
                checked = appearance.dynamicColor,
                onChange = actions::setDynamicColor,
            ),
        )
        add(
            SettingsRowUi.Toggle(
                key = "appearance-glass",
                title = "液态玻璃",
                subtitle = if (appearance.glass) "栏与浮层玻璃" else "纯色界面",
                checked = appearance.glass,
                onChange = actions::setGlass,
            ),
        )
        add(
            SettingsRowUi.Choice(
                key = "appearance-icon",
                title = "应用图标",
                value = appearance.launcherIcon.label,
                options = LauncherIcon.entries.map { icon ->
                    SettingsRowUi.Choice.Option(
                        label = icon.label,
                        selected = appearance.launcherIcon == icon,
                        onSelect = { actions.setLauncherIcon(icon) },
                    )
                },
            ),
        )
        add(
            SettingsRowUi.Choice(
                key = "appearance-name",
                title = "概览称呼",
                value = appearance.nameMode.label,
                options = NameMode.entries.map { mode ->
                    SettingsRowUi.Choice.Option(
                        label = mode.label,
                        selected = appearance.nameMode == mode,
                        onSelect = { actions.setNameMode(mode) },
                    )
                },
            ),
        )
        if (appearance.nameMode == NameMode.Nick) {
            add(
                SettingsRowUi.Action(
                    key = "appearance-nickname",
                    title = "昵称",
                    value = appearance.nickname.ifBlank { "未设置" },
                    //真正的编辑在页面里用 sheet 做；这里给空实现会让人以为点了没反应
                    onClick = { actions.editNickname(appearance.nickname) },
                ),
            )
        }
    }
    return SettingsSectionUi(
        key = "appearance",
        header = "外观",
        rows = rows,
    )
}


internal fun overviewSection(
    layout: OverviewLayout,
    actions: SettingsActions,
): SettingsSectionUi {
    val rows = layout.order.mapIndexed { index, section ->
        val visible = layout.isVisible(section)
        SettingsRowUi.Sortable(
            key = "overview-${section.name.lowercase()}",
            title = section.label,
            subtitle = if (visible && !layout.canHide(section)) "最后一张，不能隐藏" else null,
            visible = visible,
            canHide = layout.canHide(section),
            canUp = index > 0,
            canDown = index < layout.order.lastIndex,
            onToggle = { actions.setOverviewSectionVisible(section, it) },
            onMove = { up -> actions.moveOverviewSection(section, up) },
        )
    }
    return SettingsSectionUi(
        key = "overview",
        header = "概览卡片",
        rows = rows + SettingsRowUi.Action(
            key = "overview-reset",
            title = "恢复默认顺序",
            onClick = actions::resetOverview,
        ),
    )
}
