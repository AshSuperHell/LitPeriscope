package com.luolit.app.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 界面风格体系。
 *
 * - [M3E]：默认，Google Material Design 3 Expressive（动态取色 + 分段圆角列表 + 吨位色阶容器）。
 * - [Neo]：经典新拟态 + 液态玻璃折射底栏（保留切换入口）。
 */
enum class UiStyle(val id: String, val label: String) {
    M3E("M3E", "Material 3 Expressive"),
    Neo("Neo", "经典拟态"),
    ;

    companion object {
        fun of(raw: String?): UiStyle = when (raw?.trim()?.lowercase()) {
            "neo" -> Neo
            else -> M3E
        }
    }
}

/**
 * 关闭动态取色（或 Android 12 以下设备）时的 5 套精选 MD3 种子色板。
 */
enum class SeedPreset(
    val id: String,
    val label: String,
    val seedHex: String,
) {
    GoogleBlue("GoogleBlue", "Pixel 蓝", "#1A73E8"),
    LitTeal("LitTeal", "洛理青绿", "#006B5B"),
    ExpressiveViolet("ExpressiveViolet", "Expressive 紫", "#6750A4"),
    Coral("Coral", "暖珊瑚", "#C4512D"),
    Amber("Amber", "琥珀金", "#8C5000"),
    ;

    companion object {
        fun of(raw: String?): SeedPreset =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: GoogleBlue
    }
}

/**
 * 完整解析后的 M3E 色彩快照，同时供 Compose 外壳（[WebShell]）与 Web CSS 变量使用。
 */
data class ResolvedPalette(
    val bg: String,
    val surface: String,
    val surfaceLow: String,
    val surfaceHigh: String,
    val surfaceHighest: String,
    val onSurface: String,
    val onSurfaceVariant: String,
    val primary: String,
    val onPrimary: String,
    val primaryContainer: String,
    val onPrimaryContainer: String,
    val secondary: String,
    val onSecondary: String,
    val secondaryContainer: String,
    val onSecondaryContainer: String,
    val tertiary: String,
    val onTertiary: String,
    val tertiaryContainer: String,
    val onTertiaryContainer: String,
    val error: String,
    val onError: String,
    val errorContainer: String,
    val onErrorContainer: String,
    val outline: String,
    val outlineVariant: String,
    val c1: String,
    val c2: String,
    val c3: String,
    val c4: String,
    val c5: String,
    val c6: String,
    val c1Bg: String,
    val c2Bg: String,
    val c3Bg: String,
    val c4Bg: String,
    val c5Bg: String,
    val c6Bg: String,
    val c1Fg: String,
    val c2Fg: String,
    val c3Fg: String,
    val c4Fg: String,
    val c5Fg: String,
    val c6Fg: String,
    val bgArgb: Int,
) {
    fun toJsonObject(): JsonObject = buildJsonObject {
        put("bg", bg)
        put("surface", surface)
        put("surfaceLow", surfaceLow)
        put("surfaceHigh", surfaceHigh)
        put("surfaceHighest", surfaceHighest)
        put("onSurface", onSurface)
        put("onSurfaceVariant", onSurfaceVariant)
        put("primary", primary)
        put("onPrimary", onPrimary)
        put("primaryContainer", primaryContainer)
        put("onPrimaryContainer", onPrimaryContainer)
        put("secondary", secondary)
        put("onSecondary", onSecondary)
        put("secondaryContainer", secondaryContainer)
        put("onSecondaryContainer", onSecondaryContainer)
        put("tertiary", tertiary)
        put("onTertiary", onTertiary)
        put("tertiaryContainer", tertiaryContainer)
        put("onTertiaryContainer", onTertiaryContainer)
        put("error", error)
        put("onError", onError)
        put("errorContainer", errorContainer)
        put("onErrorContainer", onErrorContainer)
        put("outline", outline)
        put("outlineVariant", outlineVariant)
        put("c1", c1)
        put("c2", c2)
        put("c3", c3)
        put("c4", c4)
        put("c5", c5)
        put("c6", c6)
        put("c1Bg", c1Bg)
        put("c2Bg", c2Bg)
        put("c3Bg", c3Bg)
        put("c4Bg", c4Bg)
        put("c5Bg", c5Bg)
        put("c6Bg", c6Bg)
        put("c1Fg", c1Fg)
        put("c2Fg", c2Fg)
        put("c3Fg", c3Fg)
        put("c4Fg", c4Fg)
        put("c5Fg", c5Fg)
        put("c6Fg", c6Fg)
    }
}

object MonetPalette {

    private data class CourseToneSet(
        val accent: List<String>,
        val bg: List<String>,
        val fg: List<String>,
    )

    private val CourseLight = CourseToneSet(
        accent = listOf("#0B57D0", "#5E5CE6", "#146C2E", "#B06000", "#B3261E", "#006A6A"),
        bg = listOf("#D3E3FD", "#E3DFFF", "#C4EED0", "#FFE0B2", "#FFDAD6", "#BCECE9"),
        fg = listOf("#041E49", "#1E1659", "#072711", "#381B00", "#410E0B", "#002020"),
    )

    private val CourseDark = CourseToneSet(
        accent = listOf("#A8C7FA", "#BDB7FF", "#6DD58C", "#FFB86B", "#F2B8B5", "#80D8D6"),
        bg = listOf("#1D3354", "#2E295A", "#133C24", "#442C10", "#4F1E20", "#113B3B"),
        fg = listOf("#D3E3FD", "#E3DFFF", "#C4EED0", "#FFE0B2", "#FFDAD6", "#BCECE9"),
    )

    fun resolve(
        context: Context?,
        dark: Boolean,
        uiStyle: UiStyle,
        dynamicColor: Boolean,
        seedId: String,
        amoled: Boolean,
    ): ResolvedPalette {
        if (uiStyle == UiStyle.Neo) {
            return neoFallback(dark)
        }
        val dynamic = if (dynamicColor && context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }.getOrNull()
        } else {
            null
        }
        val base = if (dynamic != null) {
            fromColorScheme(dynamic, dark)
        } else {
            presetPalette(SeedPreset.of(seedId), dark)
        }
        return if (dark && amoled) applyAmoled(base) else base
    }

    private fun fromColorScheme(scheme: ColorScheme, dark: Boolean): ResolvedPalette {
        val bgColor = if (dark) scheme.surface else scheme.surfaceContainer
        val surfaceColor = if (dark) scheme.surfaceContainer else scheme.surfaceContainerLowest
        val tones = if (dark) CourseDark else CourseLight
        return ResolvedPalette(
            bg = hex(bgColor),
            surface = hex(surfaceColor),
            surfaceLow = hex(scheme.surfaceContainerLow),
            surfaceHigh = hex(scheme.surfaceContainerHigh),
            surfaceHighest = hex(scheme.surfaceContainerHighest),
            onSurface = hex(scheme.onSurface),
            onSurfaceVariant = hex(scheme.onSurfaceVariant),
            primary = hex(scheme.primary),
            onPrimary = hex(scheme.onPrimary),
            primaryContainer = hex(scheme.primaryContainer),
            onPrimaryContainer = hex(scheme.onPrimaryContainer),
            secondary = hex(scheme.secondary),
            onSecondary = hex(scheme.onSecondary),
            secondaryContainer = hex(scheme.secondaryContainer),
            onSecondaryContainer = hex(scheme.onSecondaryContainer),
            tertiary = hex(scheme.tertiary),
            onTertiary = hex(scheme.onTertiary),
            tertiaryContainer = hex(scheme.tertiaryContainer),
            onTertiaryContainer = hex(scheme.onTertiaryContainer),
            error = hex(scheme.error),
            onError = hex(scheme.onError),
            errorContainer = hex(scheme.errorContainer),
            onErrorContainer = hex(scheme.onErrorContainer),
            outline = hex(scheme.outline),
            outlineVariant = hex(scheme.outlineVariant),
            c1 = tones.accent[0],
            c2 = tones.accent[1],
            c3 = tones.accent[2],
            c4 = tones.accent[3],
            c5 = tones.accent[4],
            c6 = tones.accent[5],
            c1Bg = tones.bg[0],
            c2Bg = tones.bg[1],
            c3Bg = tones.bg[2],
            c4Bg = tones.bg[3],
            c5Bg = tones.bg[4],
            c6Bg = tones.bg[5],
            c1Fg = tones.fg[0],
            c2Fg = tones.fg[1],
            c3Fg = tones.fg[2],
            c4Fg = tones.fg[3],
            c5Fg = tones.fg[4],
            c6Fg = tones.fg[5],
            bgArgb = bgColor.toArgb(),
        )
    }

    private fun presetPalette(preset: SeedPreset, dark: Boolean): ResolvedPalette {
        val tones = if (dark) CourseDark else CourseLight
        return when (preset) {
            SeedPreset.GoogleBlue -> if (!dark) {
                makePalette(
                    bg = "#EFF2F8",
                    surface = "#FFFFFF",
                    surfaceLow = "#F7F9FC",
                    surfaceHigh = "#E4E8F1",
                    surfaceHighest = "#DCE1EC",
                    onSurface = "#191C22",
                    onSurfaceVariant = "#44474F",
                    primary = "#0B57D0",
                    onPrimary = "#FFFFFF",
                    primaryContainer = "#D3E3FD",
                    onPrimaryContainer = "#041E49",
                    secondary = "#4A5D7A",
                    onSecondary = "#FFFFFF",
                    secondaryContainer = "#C2E7FF",
                    onSecondaryContainer = "#001D35",
                    tertiary = "#146C2E",
                    onTertiary = "#FFFFFF",
                    tertiaryContainer = "#C4EED0",
                    onTertiaryContainer = "#072711",
                    error = "#B3261E",
                    onError = "#FFFFFF",
                    errorContainer = "#F9DEDC",
                    onErrorContainer = "#410E0B",
                    outline = "#74777F",
                    outlineVariant = "#C4C7D0",
                    tones = tones,
                )
            } else {
                makePalette(
                    bg = "#12141A",
                    surface = "#1C1F27",
                    surfaceLow = "#171A21",
                    surfaceHigh = "#262A34",
                    surfaceHighest = "#313643",
                    onSurface = "#E4E6EE",
                    onSurfaceVariant = "#C4C7D2",
                    primary = "#A8C7FA",
                    onPrimary = "#062E6F",
                    primaryContainer = "#0842A0",
                    onPrimaryContainer = "#D3E3FD",
                    secondary = "#B8C8DF",
                    onSecondary = "#223246",
                    secondaryContainer = "#004A77",
                    onSecondaryContainer = "#C2E7FF",
                    tertiary = "#6DD58C",
                    onTertiary = "#003916",
                    tertiaryContainer = "#0F5223",
                    onTertiaryContainer = "#C4EED0",
                    error = "#F2B8B5",
                    onError = "#601410",
                    errorContainer = "#8C1D18",
                    onErrorContainer = "#F9DEDC",
                    outline = "#8E919B",
                    outlineVariant = "#44474F",
                    tones = tones,
                )
            }

            SeedPreset.LitTeal -> if (!dark) {
                makePalette(
                    bg = "#ECF3F1",
                    surface = "#FFFFFF",
                    surfaceLow = "#F5FAF8",
                    surfaceHigh = "#E0EAE6",
                    surfaceHighest = "#D6E2DD",
                    onSurface = "#161D1B",
                    onSurfaceVariant = "#3F4946",
                    primary = "#006B5B",
                    onPrimary = "#FFFFFF",
                    primaryContainer = "#9EF2DE",
                    onPrimaryContainer = "#00201A",
                    secondary = "#4A635D",
                    onSecondary = "#FFFFFF",
                    secondaryContainer = "#CDE8E0",
                    onSecondaryContainer = "#06201B",
                    tertiary = "#43617A",
                    onTertiary = "#FFFFFF",
                    tertiaryContainer = "#C9E6FF",
                    onTertiaryContainer = "#001E31",
                    error = "#BA1A1A",
                    onError = "#FFFFFF",
                    errorContainer = "#FFDAD6",
                    onErrorContainer = "#410002",
                    outline = "#6F7976",
                    outlineVariant = "#BFC9C5",
                    tones = tones,
                )
            } else {
                makePalette(
                    bg = "#101514",
                    surface = "#19201E",
                    surfaceLow = "#151B19",
                    surfaceHigh = "#232B28",
                    surfaceHighest = "#2D3633",
                    onSurface = "#DFE4E1",
                    onSurfaceVariant = "#BFC9C5",
                    primary = "#81D5C2",
                    onPrimary = "#00382F",
                    primaryContainer = "#005144",
                    onPrimaryContainer = "#9EF2DE",
                    secondary = "#B1CCC4",
                    onSecondary = "#1C352F",
                    secondaryContainer = "#334B45",
                    onSecondaryContainer = "#CDE8E0",
                    tertiary = "#ACCBE4",
                    onTertiary = "#123449",
                    tertiaryContainer = "#2A4A61",
                    onTertiaryContainer = "#C9E6FF",
                    error = "#FFB4AB",
                    onError = "#690005",
                    errorContainer = "#93000A",
                    onErrorContainer = "#FFDAD6",
                    outline = "#89938F",
                    outlineVariant = "#3F4946",
                    tones = tones,
                )
            }

            SeedPreset.ExpressiveViolet -> if (!dark) {
                makePalette(
                    bg = "#F2EEF9",
                    surface = "#FFFFFF",
                    surfaceLow = "#F9F6FD",
                    surfaceHigh = "#E8E2F2",
                    surfaceHighest = "#DFD8EC",
                    onSurface = "#1D1B22",
                    onSurfaceVariant = "#494552",
                    primary = "#6750A4",
                    onPrimary = "#FFFFFF",
                    primaryContainer = "#EADDFF",
                    onPrimaryContainer = "#21005D",
                    secondary = "#625B71",
                    onSecondary = "#FFFFFF",
                    secondaryContainer = "#E8DEF8",
                    onSecondaryContainer = "#1D192B",
                    tertiary = "#7D5260",
                    onTertiary = "#FFFFFF",
                    tertiaryContainer = "#FFD8E4",
                    onTertiaryContainer = "#31111D",
                    error = "#B3261E",
                    onError = "#FFFFFF",
                    errorContainer = "#F9DEDC",
                    onErrorContainer = "#410E0B",
                    outline = "#79747E",
                    outlineVariant = "#CAC4D0",
                    tones = tones,
                )
            } else {
                makePalette(
                    bg = "#141219",
                    surface = "#1F1C26",
                    surfaceLow = "#1A1720",
                    surfaceHigh = "#292632",
                    surfaceHighest = "#34303F",
                    onSurface = "#E6E1EC",
                    onSurfaceVariant = "#CAC4D0",
                    primary = "#D0BCFF",
                    onPrimary = "#381E72",
                    primaryContainer = "#4F378B",
                    onPrimaryContainer = "#EADDFF",
                    secondary = "#CCC2DC",
                    onSecondary = "#332D41",
                    secondaryContainer = "#4A4458",
                    onSecondaryContainer = "#E8DEF8",
                    tertiary = "#EFB8C8",
                    onTertiary = "#492532",
                    tertiaryContainer = "#633B48",
                    onTertiaryContainer = "#FFD8E4",
                    error = "#F2B8B5",
                    onError = "#601410",
                    errorContainer = "#8C1D18",
                    onErrorContainer = "#F9DEDC",
                    outline = "#938F99",
                    outlineVariant = "#49454F",
                    tones = tones,
                )
            }

            SeedPreset.Coral -> if (!dark) {
                makePalette(
                    bg = "#F9EFEA",
                    surface = "#FFFFFF",
                    surfaceLow = "#FCF7F4",
                    surfaceHigh = "#F0E3DC",
                    surfaceHighest = "#E7D8D0",
                    onSurface = "#221A17",
                    onSurfaceVariant = "#52443E",
                    primary = "#B24322",
                    onPrimary = "#FFFFFF",
                    primaryContainer = "#FFDBD0",
                    onPrimaryContainer = "#3B0B00",
                    secondary = "#77574D",
                    onSecondary = "#FFFFFF",
                    secondaryContainer = "#FFDBD0",
                    onSecondaryContainer = "#2C160F",
                    tertiary = "#6A5E2F",
                    onTertiary = "#FFFFFF",
                    tertiaryContainer = "#F3E2A7",
                    onTertiaryContainer = "#221B00",
                    error = "#BA1A1A",
                    onError = "#FFFFFF",
                    errorContainer = "#FFDAD6",
                    onErrorContainer = "#410002",
                    outline = "#85736C",
                    outlineVariant = "#D7C2B9",
                    tones = tones,
                )
            } else {
                makePalette(
                    bg = "#191210",
                    surface = "#251C19",
                    surfaceLow = "#201715",
                    surfaceHigh = "#302522",
                    surfaceHighest = "#3B2F2B",
                    onSurface = "#EFE0DA",
                    onSurfaceVariant = "#D7C2B9",
                    primary = "#FFB59F",
                    onPrimary = "#601500",
                    primaryContainer = "#8D2B0D",
                    onPrimaryContainer = "#FFDBD0",
                    secondary = "#E7BDB0",
                    onSecondary = "#442A21",
                    secondaryContainer = "#5D4036",
                    onSecondaryContainer = "#FFDBD0",
                    tertiary = "#D6C68E",
                    onTertiary = "#393006",
                    tertiaryContainer = "#51461A",
                    onTertiaryContainer = "#F3E2A7",
                    error = "#FFB4AB",
                    onError = "#690005",
                    errorContainer = "#93000A",
                    onErrorContainer = "#FFDAD6",
                    outline = "#9F8D85",
                    outlineVariant = "#52443E",
                    tones = tones,
                )
            }

            SeedPreset.Amber -> if (!dark) {
                makePalette(
                    bg = "#F7F1E8",
                    surface = "#FFFFFF",
                    surfaceLow = "#FBF8F3",
                    surfaceHigh = "#ECE4D8",
                    surfaceHighest = "#E3DACB",
                    onSurface = "#201B13",
                    onSurfaceVariant = "#4E4639",
                    primary = "#855300",
                    onPrimary = "#FFFFFF",
                    primaryContainer = "#FFDCBA",
                    onPrimaryContainer = "#2B1700",
                    secondary = "#715B41",
                    onSecondary = "#FFFFFF",
                    secondaryContainer = "#FCDEBC",
                    onSecondaryContainer = "#281805",
                    tertiary = "#53643E",
                    onTertiary = "#FFFFFF",
                    tertiaryContainer = "#D6E9B9",
                    onTertiaryContainer = "#111F03",
                    error = "#BA1A1A",
                    onError = "#FFFFFF",
                    errorContainer = "#FFDAD6",
                    onErrorContainer = "#410002",
                    outline = "#807567",
                    outlineVariant = "#D1C5B4",
                    tones = tones,
                )
            } else {
                makePalette(
                    bg = "#17130E",
                    surface = "#231E17",
                    surfaceLow = "#1E1913",
                    surfaceHigh = "#2E2820",
                    surfaceHighest = "#393228",
                    onSurface = "#ECE1D4",
                    onSurfaceVariant = "#D1C5B4",
                    primary = "#FFB964",
                    onPrimary = "#472A00",
                    primaryContainer = "#653E00",
                    onPrimaryContainer = "#FFDCBA",
                    secondary = "#DEC2A2",
                    onSecondary = "#3F2D17",
                    secondaryContainer = "#57432B",
                    onSecondaryContainer = "#FCDEBC",
                    tertiary = "#BACD9E",
                    onTertiary = "#263514",
                    tertiaryContainer = "#3B4C28",
                    onTertiaryContainer = "#D6E9B9",
                    error = "#FFB4AB",
                    onError = "#690005",
                    errorContainer = "#93000A",
                    onErrorContainer = "#FFDAD6",
                    outline = "#9A8F80",
                    outlineVariant = "#4E4639",
                    tones = tones,
                )
            }
        }
    }

    private fun applyAmoled(base: ResolvedPalette): ResolvedPalette = base.copy(
        bg = "#000000",
        surface = "#111318",
        surfaceLow = "#090B0E",
        surfaceHigh = "#1A1D24",
        surfaceHighest = "#242832",
        outlineVariant = "#2C303A",
        bgArgb = 0xFF000000.toInt(),
    )

    private fun neoFallback(dark: Boolean): ResolvedPalette {
        val bg = if (dark) "#24262C" else "#E7EAF1"
        val bgInt = if (dark) 0xFF24262C.toInt() else 0xFFE7EAF1.toInt()
        val tones = if (dark) CourseDark else CourseLight
        return makePalette(
            bg = bg,
            surface = bg,
            surfaceLow = if (dark) "#212329" else "#E1E5ED",
            surfaceHigh = if (dark) "#2B2E36" else "#EDF0F6",
            surfaceHighest = if (dark) "#353944" else "#D9DEE9",
            onSurface = if (dark) "#E6E8EE" else "#2A2D36",
            onSurfaceVariant = if (dark) "#A9AFBD" else "#5F6678",
            primary = if (dark) "#A99BF2" else "#6C5CE0",
            onPrimary = if (dark) "#17131F" else "#FFFFFF",
            primaryContainer = if (dark) "#342C55" else "#E2DEFF",
            onPrimaryContainer = if (dark) "#E2DEFF" else "#241A55",
            secondary = if (dark) "#A99BF2" else "#6C5CE0",
            onSecondary = if (dark) "#17131F" else "#FFFFFF",
            secondaryContainer = if (dark) "#342C55" else "#E2DEFF",
            onSecondaryContainer = if (dark) "#E2DEFF" else "#241A55",
            tertiary = if (dark) "#7FD1AE" else "#2E8B62",
            onTertiary = if (dark) "#0E291D" else "#FFFFFF",
            tertiaryContainer = if (dark) "#1B3F30" else "#D6F2E5",
            onTertiaryContainer = if (dark) "#7FD1AE" else "#164A33",
            error = if (dark) "#F08A83" else "#C4453C",
            onError = if (dark) "#2A1113" else "#FFFFFF",
            errorContainer = if (dark) "#4A2222" else "#FBE3E1",
            onErrorContainer = if (dark) "#F08A83" else "#C4453C",
            outline = if (dark) "#3A3D45" else "#D2D7E3",
            outlineVariant = if (dark) "#2E3138" else "#E2E6EE",
            tones = tones,
            bgArgbOverride = bgInt,
        )
    }

    private fun makePalette(
        bg: String,
        surface: String,
        surfaceLow: String,
        surfaceHigh: String,
        surfaceHighest: String,
        onSurface: String,
        onSurfaceVariant: String,
        primary: String,
        onPrimary: String,
        primaryContainer: String,
        onPrimaryContainer: String,
        secondary: String,
        onSecondary: String,
        secondaryContainer: String,
        onSecondaryContainer: String,
        tertiary: String,
        onTertiary: String,
        tertiaryContainer: String,
        onTertiaryContainer: String,
        error: String,
        onError: String,
        errorContainer: String,
        onErrorContainer: String,
        outline: String,
        outlineVariant: String,
        tones: CourseToneSet,
        bgArgbOverride: Int? = null,
    ): ResolvedPalette = ResolvedPalette(
        bg = bg,
        surface = surface,
        surfaceLow = surfaceLow,
        surfaceHigh = surfaceHigh,
        surfaceHighest = surfaceHighest,
        onSurface = onSurface,
        onSurfaceVariant = onSurfaceVariant,
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = onTertiary,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        error = error,
        onError = onError,
        errorContainer = errorContainer,
        onErrorContainer = onErrorContainer,
        outline = outline,
        outlineVariant = outlineVariant,
        c1 = tones.accent[0],
        c2 = tones.accent[1],
        c3 = tones.accent[2],
        c4 = tones.accent[3],
        c5 = tones.accent[4],
        c6 = tones.accent[5],
        c1Bg = tones.bg[0],
        c2Bg = tones.bg[1],
        c3Bg = tones.bg[2],
        c4Bg = tones.bg[3],
        c5Bg = tones.bg[4],
        c6Bg = tones.bg[5],
        c1Fg = tones.fg[0],
        c2Fg = tones.fg[1],
        c3Fg = tones.fg[2],
        c4Fg = tones.fg[3],
        c5Fg = tones.fg[4],
        c6Fg = tones.fg[5],
        bgArgb = bgArgbOverride ?: parseHexArgb(bg),
    )

    private fun parseHexArgb(hex: String): Int {
        val clean = hex.removePrefix("#")
        val rgb = clean.toLongOrNull(16) ?: 0xEFF2F8L
        return (0xFF000000L or rgb).toInt()
    }

    private fun hex(color: Color): String {
        val rgb = color.toArgb() and 0xFFFFFF
        return "#%06X".format(rgb)
    }
}
