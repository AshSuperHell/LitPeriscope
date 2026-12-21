package com.luolit.app.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.model.NotifyUiState
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/* ---------------- 第 4 页：后台保活 ---------------- */

@Composable
internal fun KeepAlivePage(
    notify: NotifyUiState,
    onBack: () -> Unit,
    onSetKeepAlive: (Boolean) -> Unit,
    onSetCheckinReminder: (Boolean) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBackgroundPowerSettings: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    var confirmDisable by remember { mutableStateOf(false) }

    OnboardingBackButton(onClick = onBack)

    Text(
        text = "保持登录在线",
        style = MochiTheme.textStyles.largeTitle.copy(
            fontSize = 35.sp,
            lineHeight = 41.sp,
            fontWeight = FontWeight.ExtraBold,
        ),
        color = scheme.onSurface,
    )
    Spacer(Modifier.height(10.dp))
    Text(
        text = "建议开启后台保活并放开系统限制，减少教务、校园卡、电费与查寝掉线。",
        style = MochiTheme.textStyles.body.copy(fontSize = 17.sp, lineHeight = 25.sp),
        color = scheme.onSurfaceVariant,
    )

    Spacer(Modifier.height(20.dp))

    // 1. 总开关
    val toggleShape = RoundedCornerShape(22.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(toggleShape)
            .background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.65f), toggleShape)
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            GlyphBadge(
                icon = LitIcons.Heartbeat,
                container = scheme.primaryContainer.copy(alpha = 0.45f),
                tint = scheme.onPrimaryContainer,
                size = 42.dp,
            )
            Text(
                text = "后台会话保活",
                style = MochiTheme.textStyles.titleMedium.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            MochiSwitch(
                checked = notify.keepAliveOn,
                onCheckedChange = { on ->
                    if (on) onSetKeepAlive(true) else confirmDisable = true
                },
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "每 15 分钟静默续一次教务与统一身份会话，不发打扰通知。",
            style = MochiTheme.textStyles.body.copy(fontSize = 16.sp, lineHeight = 24.sp),
            color = scheme.onSurfaceVariant,
        )
    }

    Spacer(Modifier.height(12.dp))

    // 2. 电池优化白名单
    AccountConnectCard(
        icon = LitIcons.Power,
        iconBg = TealAccent.copy(alpha = 0.18f),
        iconTint = TealIconTint,
        title = "电池优化白名单",
        subtitle = "避免熄屏后系统把后台保活休眠或清理",
        done = notify.ignoringBatteryOptimizations,
        doneLabel = "已放行",
        actionLabel = "去设置",
        actionEnabled = true,
        onAction = onOpenBatterySettings,
    )

    Spacer(Modifier.height(12.dp))

    // 3. 厂商后台限制：OriginOS 等在「后台耗电管理」中再管一道
    AccountConnectCard(
        icon = LitIcons.Shield,
        iconBg = scheme.secondaryContainer.copy(alpha = 0.55f),
        iconTint = scheme.onSecondaryContainer,
        title = "允许无限制后台运行",
        subtitle = "在系统「后台耗电管理」中把本应用设为允许后台耗电",
        done = false,
        doneLabel = "",
        actionLabel = "去设置",
        actionEnabled = true,
        onAction = onOpenBackgroundPowerSettings,
    )

    Spacer(Modifier.height(12.dp))

    // 4. 精确闹钟
    AccountConnectCard(
        icon = LitIcons.Clock,
        iconBg = scheme.primaryContainer.copy(alpha = 0.48f),
        iconTint = scheme.onPrimaryContainer,
        title = "允许精确闹钟",
        subtitle = "让保活探针与晚间查寝提醒能够按时触发",
        done = notify.exactAlarmAllowed,
        doneLabel = "已允许",
        actionLabel = "去设置",
        actionEnabled = true,
        onAction = onOpenExactAlarmSettings,
    )

    Spacer(Modifier.height(12.dp))

    // 5. 可选：通知权限（非强制，建议开启以便接收晚间查寝 / 课前 / 电费提醒）
    AccountConnectCard(
        icon = LitIcons.Bell,
        iconBg = TealAccent.copy(alpha = 0.14f),
        iconTint = TealIconTint,
        title = "通知权限（可选）",
        subtitle = "接收课前、低电费与晚间查寝提醒，不开启也能正常使用",
        done = notify.notificationsAllowed,
        doneLabel = "已允许",
        actionLabel = "去开启",
        actionEnabled = true,
        onAction = onOpenNotificationSettings,
    )

    Spacer(Modifier.height(12.dp))

    // 6. 可选：晚间查寝提醒（默认关闭，用户自愿开启）
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(toggleShape)
            .background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.65f), toggleShape)
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            GlyphBadge(
                icon = LitIcons.Checkin,
                container = scheme.secondaryContainer.copy(alpha = 0.55f),
                tint = scheme.onSecondaryContainer,
                size = 42.dp,
            )
            Text(
                text = "晚间查寝提醒（可选）",
                style = MochiTheme.textStyles.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            MochiSwitch(
                checked = notify.checkinReminderOn,
                onCheckedChange = onSetCheckinReminder,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "每晚 20:35 自动核对是否在考勤名单内，未签时提醒一次；也可跳过，之后随时在「设置 → 提醒」里开启。",
            style = MochiTheme.textStyles.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = scheme.onSurfaceVariant,
        )
    }

    Spacer(Modifier.height(16.dp))

    val missing = buildList {
        if (!notify.ignoringBatteryOptimizations) add("电池优化白名单")
        if (!notify.exactAlarmAllowed) add("精确闹钟")
    }
    val statusText = when {
        !notify.keepAliveOn -> "现在也可以先跳过直接点下一步，之后随时可在「设置 → 账户」里开启。"
        missing.isEmpty() -> "基础权限已放行；厂商后台限制请点「允许无限制后台运行」确认。"
        else -> "还差${missing.joinToString("、")}，建议顺手放开；暂不设置也能先点下一步。"
    }
    Text(
        text = statusText,
        style = MochiTheme.textStyles.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
        color = if (notify.keepAliveOn && missing.isEmpty()) TealIconTint else scheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )

    MochiConfirmationDialog(
        visible = confirmDisable,
        onDismissRequest = { confirmDisable = false },
        title = "关闭后台保活？",
        message = "关闭后不再每 15 分钟自动续教务与统一身份会话，可能更快掉线。确定关闭吗？",
        actions = persistentListOf(
            MochiDialogAction(
                label = "保持开启",
                role = MochiDialogActionRole.Cancel,
                onClick = { confirmDisable = false },
            ),
            MochiDialogAction(
                label = "确认关闭",
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    confirmDisable = false
                    onSetKeepAlive(false)
                },
            ),
        ),
    )
}
