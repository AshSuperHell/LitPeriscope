package com.openlit.litkoi.model

//它不是「好看的装饰」而是「用户能感知的流畅度」，所以做成开关，由用户自己选。
data class AppearanceUiState(
    val dark: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.Light,
    val dynamicColor: Boolean = true,
    val themeSeed: Long = ThemeSeed.LitBlue.argb,
    //关掉省 UI 线程时间。
    val glass: Boolean = true,
    val nameMode: NameMode = NameMode.Real,
    val nickname: String = "",
    val launcherIcon: LauncherIcon = LauncherIcon.Default,
)

//值会落到偏好文件与同步包里，只追加、不改已有色号，否则老用户存的颜色会变成另一个。
enum class ThemeSeed(val label: String, val argb: Long) {
    LitBlue("洛理蓝", 0xFF4659C7),
    Lake("湖蓝", 0xFF0B84C9),
    Jade("翠绿", 0xFF0E9F6E),
    Violet("紫罗兰", 0xFF7C4DFF),
    Rose("玫红", 0xFFE0427A),
    Amber("橙", 0xFFF57C00),
    ;

    companion object {
        fun of(argb: Long): ThemeSeed = entries.firstOrNull { it.argb == argb } ?: LitBlue
    }
}
