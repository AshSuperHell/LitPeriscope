package com.luolit.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.luolit.app.ui.theme.LitKbTheme
import com.luolit.app.ui.theme.ThemeMode
import com.luolit.app.ui.theme.ThemeSpec
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * dock 两种样式的渲染冒烟测试。
 *
 * 断言很轻（五个入口都在、能画出一张非空白图），目的有两个：
 *  - 胶囊样式的布局是纯手写的（悬浮、圆角、阴影、内边距），改一处就可能把文字挤出屏幕，
 *    真机验证成本高，这里先兜住「画不出来」这类硬伤；
 *  - 顺带把当前样式导出一张 PNG 到 `app/build/preview/`，本地肉眼过一眼。
 *
 * 用 NATIVE 图形模式才真的走一遍绘制；`captureToImage` 在 Robolectric 下会卡在
 * forceRedraw，所以这里直接把 decorView 画到 Bitmap 上。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class DockBarTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun render(name: String, dark: Boolean, style: DockStyle) {
        rule.setContent {
            LitKbTheme(spec = ThemeSpec(mode = if (dark) ThemeMode.Dark else ThemeMode.Light)) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        // 高亮与指示器都读分页状态：给一个停在「课表」的 PagerState
                        val pager = remember {
                            PagerState(currentPage = Route.entries.indexOf(Route.Week)) { Route.entries.size }
                        }
                        DockBar(
                            style = style,
                            routes = Route.entries,
                            pager = pager,
                            onSelect = {},
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        // 五个入口的文案都在，说明窄条里没有被挤掉的项
        Route.entries.forEach { route ->
            rule.onNodeWithText(route.label).assertIsDisplayed()
        }

        val view = rule.activity.window.decorView
        if (view.width == 0 || view.height == 0) {
            val w = 1233
            val h = 2673
            view.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, w, h)
        }
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        assertTrue("$name 渲染结果是空白图，说明 dock 根本没画出来", hasContent(bmp))

        val dir = File("build/preview").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** 底部 160px 的条带里必须有至少两种颜色，否则就是一条纯色空白。 */
    private fun hasContent(bmp: Bitmap): Boolean {
        val colors = HashSet<Int>()
        val top = (bmp.height - 160).coerceAtLeast(0)
        var y = top
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                colors.add(bmp.getPixel(x, y))
                if (colors.size > 4) return true
                x += 3
            }
            y += 3
        }
        return colors.size > 2
    }

    @Test
    fun `经典样式五个入口齐全`() = render("classic_light", dark = false, style = DockStyle.Classic)

    @Test
    fun `胶囊样式五个入口齐全`() = render("capsule_light", dark = false, style = DockStyle.Capsule)

    @Test
    fun `胶囊样式深色主题可渲染`() = render("capsule_dark", dark = true, style = DockStyle.Capsule)
}
