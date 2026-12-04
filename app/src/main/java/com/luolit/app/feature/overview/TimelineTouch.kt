package com.luolit.app.feature.overview

/**
 * 触点横坐标 → 周下标。
 *
 * 学期进度条的竖条按 weight 均分宽度、间距固定，因此这里按「格宽」折算；
 * 换算不精确到像素也没关系，落点始终夹在合法区间内。
 *
 * 这是纯函数，不依赖 Compose，新旧界面共用同一套算法。
 */
internal fun indexAt(x: Float, stripWidth: Float, count: Int): Int? {
    if (count <= 0 || stripWidth <= 0f) return null
    val cell = stripWidth / count
    return (x / cell).toInt().coerceIn(0, count - 1)
}
