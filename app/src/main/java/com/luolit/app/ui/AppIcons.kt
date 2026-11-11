package com.luolit.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 应用内的自绘图标。
 *
 * 为什么不用 Material 的 DateRange / EventNote：那两个在原尺寸下都是「带行的纸」，
 * 缩到 20dp 后几乎一模一样，dock 上「课表」和「考试」经常点错。
 * 这里按语义重画：
 *  - 课表 = 网格 + 色块（看得见格子与排课）
 *  - 考试 = 卷面 + 对勾（纸+折角，与网格完全不同）
 *
 * 线条统一 1.6dp、圆角圆头，和 Material 图标的视觉重量对齐；用描边而不是实心，
 * 选中/未选中只靠 tint 变色，不会出现实心图标抢视觉焦点的问题。
 */
object AppIcons {

    /** 课表：表格（表头 + 2×2 网格 + 一格已排课）。 */
    val Timetable: ImageVector by lazy {
        ImageVector.Builder(
            name = "Timetable",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // 外框
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.5f) {
                roundRect(3.6f, 4.2f, 20.4f, 20.2f, 2.6f)
            }
            // 表头分隔线
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.5f) {
                moveTo(3.6f, 9f)
                lineTo(20.4f, 9f)
            }
            // 2×2 网格：一竖一横，明确是「格子」而不是「窗口」
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.5f) {
                moveTo(12f, 9f)
                lineTo(12f, 20.2f)
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.5f) {
                moveTo(3.6f, 14.6f)
                lineTo(20.4f, 14.6f)
            }
            // 右下角一格填实：暗示这一格有课
            path(fill = SolidColor(Color.Black)) {
                roundRect(13.6f, 16f, 18.6f, 19f, 0.8f)
            }
        }.build()
    }

    /** 考试：带折角的卷面 + 对勾。 */
    val Exam: ImageVector by lazy {
        ImageVector.Builder(
            name = "Exam",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // 卷面轮廓（右上角折起）
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f) {
                moveTo(5.2f, 3.6f)
                lineTo(14.4f, 3.6f)
                lineTo(19f, 8.2f)
                lineTo(19f, 20.4f)
                lineTo(5.2f, 20.4f)
                close()
            }
            // 折角
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f) {
                moveTo(14.4f, 3.6f)
                lineTo(14.4f, 8.2f)
                lineTo(19f, 8.2f)
            }
            // 对勾：答完的卷子
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(8.2f, 13.4f)
                lineTo(10.6f, 15.8f)
                lineTo(15f, 11.4f)
            }
        }.build()
    }
}

/** 在 [PathBuilder] 上画一个圆角矩形。四角用二次贝塞尔近似，24dp 视口下肉眼看不出差别。 */
private fun PathBuilder.roundRect(left: Float, top: Float, right: Float, bottom: Float, radius: Float) {
    moveTo(left + radius, top)
    lineTo(right - radius, top)
    quadTo(right, top, right, top + radius)
    lineTo(right, bottom - radius)
    quadTo(right, bottom, right - radius, bottom)
    lineTo(left + radius, bottom)
    quadTo(left, bottom, left, bottom - radius)
    lineTo(left, top + radius)
    quadTo(left, top, left + radius, top)
    close()
}
