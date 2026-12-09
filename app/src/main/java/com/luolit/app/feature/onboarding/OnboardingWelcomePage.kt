package com.luolit.app.feature.onboarding

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luolit.app.R
import com.luolit.app.core.designsystem.icon.LitIcons
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/* ---------------- 第 1 页：欢迎页 ---------------- */

@Composable
internal fun WelcomePage() {
    val scheme = MochiTheme.colorScheme
    Spacer(Modifier.height(14.dp))

    Box(
        modifier = Modifier
            .size(62.dp)
            .shadow(10.dp, RoundedCornerShape(19.dp), spotColor = scheme.primary.copy(alpha = 0.22f))
            .clip(RoundedCornerShape(19.dp))
            .background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.65f), RoundedCornerShape(19.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.mipmap.ic_launcher_foreground),
            contentDescription = "洛理Lite 图标",
            modifier = Modifier.size(66.dp),
            contentScale = ContentScale.Crop,
        )
    }

    Spacer(Modifier.height(22.dp))

    Text(
        text = "欢迎使用",
        style = MochiTheme.textStyles.largeTitle.copy(
            fontSize = 38.sp,
            lineHeight = 44.sp,
            fontWeight = FontWeight.ExtraBold,
        ),
        color = scheme.onSurface,
    )
    Text(
        text = "洛理Lite",
        style = MochiTheme.textStyles.largeTitle.copy(
            fontSize = 48.sp,
            lineHeight = 54.sp,
            fontWeight = FontWeight.ExtraBold,
        ),
        color = scheme.primary,
    )

    Spacer(Modifier.height(16.dp))

    Text(
        text = "接下来，我们会一起连接校园账号，\n再选一个你喜欢的界面。",
        style = MochiTheme.textStyles.body.copy(fontSize = 17.sp, lineHeight = 26.sp),
        color = scheme.onSurfaceVariant,
    )

    Spacer(Modifier.height(28.dp))

    // 示例课表卡片舞台（纯视觉示例，遵循设计稿比例与留白）
    val heroShape = RoundedCornerShape(28.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(heroShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        scheme.surfaceContainerHigh,
                        scheme.primaryContainer.copy(alpha = 0.52f),
                    ),
                ),
            )
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.65f), heroShape)
            .drawBehind {
                val ringColor = scheme.surface.copy(alpha = 0.55f)
                val center = Offset(size.width * 0.92f, size.height * 0.04f)
                drawCircle(color = ringColor, radius = size.width * 0.45f, center = center, style = Stroke(1.5.dp.toPx()))
                drawCircle(color = ringColor, radius = size.width * 0.54f, center = center, style = Stroke(1.5.dp.toPx()))
            }
            .padding(22.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(14.dp, RoundedCornerShape(23.dp), spotColor = scheme.primary.copy(alpha = 0.2f))
                .clip(RoundedCornerShape(23.dp))
                .background(scheme.surfaceContainer)
                .padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GlyphBadge(
                    icon = LitIcons.Schedule,
                    container = scheme.primaryContainer.copy(alpha = 0.48f),
                    tint = scheme.onPrimaryContainer,
                    size = 40.dp,
                )
                Text(
                    text = "今日课表",
                    style = MochiTheme.textStyles.titleMedium.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                    color = scheme.onSurface,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "12月9日 · 星期三",
                style = MochiTheme.textStyles.body.copy(fontSize = 15.sp),
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            SampleCourseCard(
                title = "Web 程序设计",
                time = "10:00–11:40",
                accent = scheme.primary,
                tint = scheme.primaryContainer.copy(alpha = 0.36f),
            )
            Spacer(Modifier.height(8.dp))
            SampleCourseCard(
                title = "大学英语",
                time = "14:30–16:10",
                accent = TealAccent,
                tint = TealAccent.copy(alpha = 0.14f),
            )
        }
    }
}

@Composable
private fun SampleCourseCard(
    title: String,
    time: String,
    accent: Color,
    tint: Color,
) {
    val scheme = MochiTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(tint)
            .padding(vertical = 10.dp, horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(36.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(accent),
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                text = title,
                style = MochiTheme.textStyles.body.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = time,
                style = MochiTheme.textStyles.footnote.copy(fontSize = 15.sp),
                color = scheme.onSurfaceVariant,
            )
        }
    }
}