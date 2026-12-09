package com.luolit.app.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.theme.LitTheme
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.ThemeMode
import com.luolit.app.model.ThemeSeed
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiTabBar
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBarBackdrop
import ui.feice.mochi.theme.MochiTheme

/**
 * 首次引导第 4 页：外观预览。
 *
 * 严格按原生实现两点核心体验：
 * 1. 深浅模式、主题色、跟随壁纸直接写入 `AppearanceController`，实时刷新当前引导整页的 `LitTheme`；
 * 2. 「液态玻璃」卡片内直接渲染项目原生的 [MochiTabBar]（仅含概览、课表、考试、成绩四项），
 *    复用真实 [MochiTheme.materials.bar] 与 [rememberMochiBarBackdrop] 背景采样，自带按压、拖动和松手吸附。
 */
@Composable
internal fun OnboardingAppearancePage(
    appearance: AppearanceUiState,
    actions: OnboardingActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    val seedColor = Color(appearance.themeSeed)

    Column(modifier = modifier.fillMaxWidth()) {
        OnboardingBackButton(onClick = onBack)

        Text(
            text = "选个喜欢的界面",
            style = MochiTheme.textStyles.largeTitle.copy(
                fontSize = 35.sp,
                lineHeight = 41.sp,
                fontWeight = FontWeight.ExtraBold,
            ),
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "点一下，看整页怎么变。",
            style = MochiTheme.textStyles.body.copy(fontSize = 17.sp, lineHeight = 25.sp),
            color = scheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(18.dp))

        // 深浅模式三选一：每张缩略图用原生 LitTheme 渲染，切色或切壁纸时缩略图同步跟着变
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ThemeModeCard(
                label = "浅色",
                selected = appearance.themeMode == ThemeMode.Light,
                onClick = { actions.setThemeMode(ThemeMode.Light) },
                modifier = Modifier.weight(1f),
            ) {
                LitTheme(
                    darkTheme = false,
                    dynamicColor = appearance.dynamicColor,
                    glass = false,
                    seedColor = seedColor,
                ) {
                    SingleModeThumbnail(icon = LitIcons.Sun)
                }
            }
            ThemeModeCard(
                label = "深色",
                selected = appearance.themeMode == ThemeMode.Dark,
                onClick = { actions.setThemeMode(ThemeMode.Dark) },
                modifier = Modifier.weight(1f),
            ) {
                LitTheme(
                    darkTheme = true,
                    dynamicColor = appearance.dynamicColor,
                    glass = false,
                    seedColor = seedColor,
                ) {
                    SingleModeThumbnail(icon = LitIcons.Moon)
                }
            }
            ThemeModeCard(
                label = "跟随系统",
                selected = appearance.themeMode == ThemeMode.System,
                onClick = { actions.setThemeMode(ThemeMode.System) },
                modifier = Modifier.weight(1f),
            ) {
                SystemModeThumbnail(
                    dynamicColor = appearance.dynamicColor,
                    seedColor = seedColor,
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        // 主题色标题 + 跟随壁纸开关
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "主题色",
                style = MochiTheme.textStyles.titleMedium.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "跟随壁纸",
                    style = MochiTheme.textStyles.body.copy(fontSize = 15.sp),
                    color = scheme.onSurfaceVariant,
                )
                MochiSwitch(
                    checked = appearance.dynamicColor,
                    onCheckedChange = actions::setDynamicColor,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // 6 枚主题色色板（点击任一色块会自动关闭跟随壁纸并立即换色）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(19.dp))
                .background(scheme.surfaceContainer)
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.65f), RoundedCornerShape(19.dp))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ThemeSeed.entries.forEach { seed ->
                val active = !appearance.dynamicColor && appearance.themeSeed == seed.argb
                ThemeSwatchCircle(
                    label = seed.label,
                    color = Color(seed.argb),
                    selected = active,
                    onClick = { actions.setThemeSeed(seed.argb) },
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // 液态玻璃开关 + 原生 MochiTabBar 交互体验卡片
        LiquidGlassPreviewCard(
            glassOn = appearance.glass,
            onGlassChange = actions::setGlass,
        )
    }
}

@Composable
private fun ThemeModeCard(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    thumbnail: @Composable () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val borderColor = if (selected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.65f)
    val borderWidth = if (selected) 2.dp else 1.dp

    Column(
        modifier = modifier
            .clip(shape)
            .background(scheme.surfaceContainer)
            .border(borderWidth, borderColor, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(start = 5.dp, end = 5.dp, top = 5.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(13.dp)),
        ) {
            thumbnail()
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = label,
            style = MochiTheme.textStyles.body.copy(
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            ),
            color = if (selected) scheme.primary else scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SingleModeThumbnail(icon: String) {
    val scheme = MochiTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        LitIcon(name = icon, tint = scheme.primary, size = 14.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(scheme.surfaceContainerHigh),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(0.68f)
                .height(7.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(scheme.primaryContainer),
        )
    }
}

@Composable
private fun SystemModeThumbnail(
    dynamicColor: Boolean,
    seedColor: Color,
) {
    Row(modifier = Modifier.fillMaxSize()) {
        LitTheme(
            darkTheme = false,
            dynamicColor = dynamicColor,
            glass = false,
            seedColor = seedColor,
        ) {
            val light = MochiTheme.colorScheme
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(light.background)
                    .padding(start = 9.dp, top = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            ) {
                LitIcon(name = LitIcons.Sun, tint = light.primary, size = 13.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp))
                        .background(light.surfaceContainerHigh),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(7.dp)
                        .clip(RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp))
                        .background(light.primaryContainer)
                        .align(Alignment.End),
                )
            }
        }
        LitTheme(
            darkTheme = true,
            dynamicColor = dynamicColor,
            glass = false,
            seedColor = seedColor,
        ) {
            val dark = MochiTheme.colorScheme
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(dark.background)
                    .padding(end = 9.dp, top = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.End,
            ) {
                LitIcon(name = LitIcons.Moon, tint = dark.primary, size = 13.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp))
                        .background(dark.surfaceContainerHigh),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(7.dp)
                        .clip(RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp))
                        .background(dark.primaryContainer)
                        .align(Alignment.Start),
                )
            }
        }
    }
}

@Composable
private fun ThemeSwatchCircle(
    label: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(37.dp)
                    .border(2.dp, color, CircleShape),
            )
        }
        Box(
            modifier = Modifier
                .size(29.dp)
                .clip(CircleShape)
                .background(color),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                LitIcon(
                    name = LitIcons.Checkmark,
                    tint = Color.White,
                    size = 16.dp,
                )
            }
        }
    }
}

@Composable
private fun LiquidGlassPreviewCard(
    glassOn: Boolean,
    onGlassChange: (Boolean) -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val cardShape = RoundedCornerShape(22.dp)
    var previewTab by remember { mutableIntStateOf(0) }
    val previewItems = remember {
        persistentListOf(
            previewTabItem("概览", LitIcons.Overview),
            previewTabItem("课表", LitIcons.Schedule),
            previewTabItem("考试", LitIcons.Exams),
            previewTabItem("成绩", LitIcons.Grades),
        )
    }
    // 复用项目现有玻璃材质与背景采样：底栏背后录一份柔和主题底色供 AGSL 玻璃折射取样，
    // 拨动上方开关时 LitTheme 立刻更新 MochiTheme.materials.bar，当场在玻璃与实色之间切换。
    val previewBackdrop = rememberMochiBarBackdrop(scheme.surfaceContainer)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.65f), cardShape)
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "液态玻璃",
                    style = MochiTheme.textStyles.titleMedium.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "按住底栏拖动，松手选中。",
                    style = MochiTheme.textStyles.body.copy(fontSize = 15.sp),
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "开启后会增加渲染开销",
                    style = MochiTheme.textStyles.body.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                )
            }
            MochiSwitch(
                checked = glassOn,
                onCheckedChange = onGlassChange,
            )
        }

        Spacer(Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) {
            // 仅作为底栏玻璃的真实背景采样源，不含任何额外列表或跳转内容
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .mochiBackdropSource(previewBackdrop)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                scheme.primaryContainer.copy(alpha = 0.34f),
                                scheme.surfaceContainerHigh.copy(alpha = 0.72f),
                                scheme.primaryContainer.copy(alpha = 0.24f),
                            ),
                        ),
                    ),
            )
            MochiTabBar(
                selectedIndex = previewTab,
                onSelect = { previewTab = it },
                items = previewItems,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                windowInsets = WindowInsets(0, 0, 0, 0),
                material = MochiTheme.materials.bar,
                backdrop = previewBackdrop,
            )
        }
    }
}

private fun previewTabItem(
    label: String,
    iconName: String,
): MochiTabItem = MochiTabItem(
    label = label,
    selectedIcon = { tint ->
        LitIcon(
            name = iconName,
            tint = tint,
            size = PreviewTabIconSize,
            filled = true,
            contentDescription = label,
        )
    },
    icon = { tint ->
        LitIcon(
            name = iconName,
            tint = tint,
            size = PreviewTabIconSize,
            contentDescription = label,
        )
    },
)

private val PreviewTabIconSize = 22.dp
