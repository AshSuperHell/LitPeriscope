package com.luolit.app.feature.onboarding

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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/* ---------------- 第 2 页：账号与隐私 ---------------- */

@Composable
internal fun PrivacyPage(onBack: () -> Unit) {
    val scheme = MochiTheme.colorScheme

    OnboardingBackButton(onClick = onBack)

    Text(
        text = "账号与隐私",
        style = MochiTheme.textStyles.largeTitle.copy(
            fontSize = 35.sp,
            lineHeight = 41.sp,
            fontWeight = FontWeight.ExtraBold,
        ),
        color = scheme.onSurface,
    )

    Spacer(Modifier.height(18.dp))

    // 盾牌徽章视觉区
    val artShape = RoundedCornerShape(25.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(138.dp)
            .clip(artShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        scheme.surfaceContainer,
                        scheme.primaryContainer.copy(alpha = 0.42f),
                    ),
                ),
            )
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.65f), artShape)
            .drawBehind {
                val ring = scheme.primary.copy(alpha = 0.22f)
                drawOval(
                    color = ring,
                    topLeft = Offset(size.width * 0.22f, size.height * 0.20f),
                    size = androidx.compose.ui.geometry.Size(size.width * 0.56f, size.height * 0.60f),
                    style = Stroke(1.dp.toPx()),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(82.dp)
                .rotate(-7f)
                .shadow(12.dp, RoundedCornerShape(26.dp), spotColor = scheme.primary.copy(alpha = 0.22f))
                .clip(RoundedCornerShape(26.dp))
                .background(scheme.surfaceContainer.copy(alpha = 0.88f))
                .border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(26.dp)),
            contentAlignment = Alignment.Center,
        ) {
            LitIcon(
                name = LitIcons.Shield,
                tint = scheme.primary,
                size = 42.dp,
            )
        }
    }

    Spacer(Modifier.height(14.dp))

    PrivacyClaimRow(
        icon = LitIcons.Lock,
        title = "密码加密保存在本机",
        body = "账号密码仅用于对应服务的登录，密码和登录状态不进入备份。",
        showDivider = true,
    )
    PrivacyClaimRow(
        icon = LitIcons.School,
        title = "教务数据只读",
        body = "用来查看课表、成绩和考试。",
        showDivider = true,
    )
    PrivacyClaimRow(
        icon = LitIcons.Cloud,
        title = "备份由你选择",
        body = "连接坚果云后，可把课表和设置等数据备份到你自己的网盘。",
        showDivider = false,
    )
}

@Composable
private fun PrivacyClaimRow(
    icon: String,
    title: String,
    body: String,
    showDivider: Boolean,
) {
    val scheme = MochiTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 15.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlyphBadge(
                icon = icon,
                container = scheme.primaryContainer.copy(alpha = 0.42f),
                tint = scheme.onPrimaryContainer,
                size = 38.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MochiTheme.textStyles.titleMedium.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold),
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = body,
                    style = MochiTheme.textStyles.body.copy(fontSize = 16.sp, lineHeight = 24.sp),
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(scheme.outlineVariant.copy(alpha = 0.55f)),
            )
        }
    }
}