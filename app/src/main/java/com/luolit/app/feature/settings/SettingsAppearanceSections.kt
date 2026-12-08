package com.luolit.app.feature.settings

import com.luolit.app.feature.overview.OverviewLayout
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.LauncherIcon
import com.luolit.app.model.NameMode
import com.luolit.app.model.ThemeMode
import com.luolit.app.model.ThemeSeed

/** 设置页的外观与概览卡片两组。入口仍由 `SettingsMapper` 组装。 */

/**
 * 外观组。
 *
 * **只放真正生效的项**。曾经这一带列过一行「AMOLED、dock 形态、课表视图/天数/隐藏空周末
 * 暂时不放」的说明 —— 那几项后来连同底层偏好一起删了：它们在新界面一个消费方都没有，
 * 留着偏好键只会让下一个人以为「功能已实现、只差接线」。约定见 `docs/NAMING.md`。
 */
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
        // 昵称只在「用昵称」时才有意义：显示着却改不了，比不显示更让人困惑。
        //
        // 这一行**只展示、不在这里编辑**：输入框要占据一整个 cell（MochiTextField 的
        // 高度和列表行的 52dp 对不上），塞进列表会把整组的高度节奏打乱。
        // 编辑入口是行尾那个「改」，页面用 sheet 打开输入框，见 SettingsScreen。
        if (appearance.nameMode == NameMode.Nick) {
            add(
                SettingsRowUi.Action(
                    key = "appearance-nickname",
                    title = "昵称",
                    value = appearance.nickname.ifBlank { "未设置" },
                    // 真正的编辑在页面里用 sheet 做；这里给空实现会让人以为点了没反应，
                    // 所以由 ViewModel 提供一个「打开编辑」的意图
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

/* ---------------- 概览卡片 ---------------- */

/**
 * 概览卡片的顺序与显隐。
 *
 * 模型（`moved` / `withVisible` / `canHide` / 持久化）早在概览页上线时就写好了，
 * 但三个写方法一直零调用 —— 用户能看见卡片，却调不了顺序、关不掉「寝室电费」
 * 这种自己用不上的卡（见 `docs/DEFECTS.md` D2）。这一组就是那三个方法的消费方。
 *
 * 每张卡一行，三件事挤在一行里：上移、下移、显隐。隐藏的卡**不消失**，
 * 仍在列表里、仍在原位置 —— 只是开关关着。否则「关掉之后想再打开」就要
 * 翻遍整个列表找它。
 */
internal fun overviewSection(
    layout: OverviewLayout,
    actions: SettingsActions,
): SettingsSectionUi {
    val rows = layout.order.mapIndexed { index, section ->
        val visible = layout.isVisible(section)
        SettingsRowUi.Sortable(
            key = "overview-${section.name.lowercase()}",
            title = section.label,
            // 只有「关不掉」那一种情况需要解释；其余留空，行高才整齐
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
