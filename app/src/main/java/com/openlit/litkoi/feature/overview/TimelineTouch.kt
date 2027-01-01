package com.openlit.litkoi.feature.overview

internal fun indexAt(x: Float, stripWidth: Float, count: Int): Int? {
    if (count <= 0 || stripWidth <= 0f) return null
    val cell = stripWidth / count
    return (x / cell).toInt().coerceIn(0, count - 1)
}
