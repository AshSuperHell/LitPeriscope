package com.luolit.app.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.model.DavPreset
import com.luolit.app.model.DavUiState
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/* ---------------- 第 3 页：连接你的账号 ---------------- */

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountsPage(
    eduLoggedIn: Boolean,
    ssoLoggedIn: Boolean,
    cloudStatus: OnboardingCloudStatus,
    busyFlow: AccountFlow?,
    onBack: () -> Unit,
    onLoginEdu: () -> Unit,
    onLoginSso: () -> Unit,
    onOpenCloud: () -> Unit,
    onSkipCloud: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme

    OnboardingBackButton(onClick = onBack)

    Text(
        text = "连接你的账号",
        style = MochiTheme.textStyles.largeTitle.copy(
            fontSize = 35.sp,
            lineHeight = 41.sp,
            fontWeight = FontWeight.ExtraBold,
        ),
        color = scheme.onSurface,
    )
    Spacer(Modifier.height(10.dp))
    Text(
        text = "登录后可查看课表、成绩、校园卡与电费；也可以先跳过，之后在设置中登录。坚果云为可选项。",
        style = MochiTheme.textStyles.body.copy(fontSize = 17.sp, lineHeight = 25.sp),
        color = scheme.onSurfaceVariant,
    )

    Spacer(Modifier.height(20.dp))

    // 1. 教务系统
    AccountConnectCard(
        icon = LitIcons.School,
        iconBg = scheme.primaryContainer.copy(alpha = 0.45f),
        iconTint = scheme.onPrimaryContainer,
        title = "教务系统",
        subtitle = "查看课表、成绩与考试",
        done = eduLoggedIn,
        doneLabel = "已登录",
        actionLabel = "登录",
        actionEnabled = busyFlow == null,
        onAction = onLoginEdu,
    )

    Spacer(Modifier.height(12.dp))

    // 2. 学校统一认证
    AccountConnectCard(
        icon = LitIcons.Card,
        iconBg = TealAccent.copy(alpha = 0.18f),
        iconTint = TealIconTint,
        title = "学校统一认证",
        subtitle = "查看校园卡与寝室电费",
        done = ssoLoggedIn,
        doneLabel = "已登录",
        actionLabel = "登录",
        actionEnabled = busyFlow == null,
        onAction = onLoginSso,
    )

    Spacer(Modifier.height(12.dp))

    // 3. 坚果云备份
    val cloudShape = RoundedCornerShape(22.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cloudShape)
            .background(scheme.surfaceContainerHigh)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.65f), cloudShape)
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            GlyphBadge(
                icon = LitIcons.Cloud,
                container = scheme.primaryContainer.copy(alpha = 0.48f),
                tint = scheme.onPrimaryContainer,
                size = 42.dp,
            )
            Text(
                text = "坚果云备份",
                style = MochiTheme.textStyles.titleMedium.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "同步课表、考试与设置。可选，之后可在设置中开启。",
            style = MochiTheme.textStyles.body.copy(fontSize = 16.sp, lineHeight = 24.sp),
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))

        when (cloudStatus) {
            OnboardingCloudStatus.NotConnected -> {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MochiButton(
                        onClick = onOpenCloud,
                        style = MochiButtonStyle.Tonal,
                        enabled = busyFlow == null,
                        minHeight = 46.dp,
                        contentPadding = PaddingValues(horizontal = 18.dp),
                    ) {
                        Text("连接")
                    }
                    MochiButton(
                        onClick = onSkipCloud,
                        style = MochiButtonStyle.Text,
                        enabled = busyFlow == null,
                        minHeight = 46.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp),
                    ) {
                        Text("跳过")
                    }
                }
            }

            OnboardingCloudStatus.Connected -> {
                DoneStatusBadge(label = "已连接")
            }

            OnboardingCloudStatus.Skipped -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "已跳过 · 可在设置中连接",
                        style = MochiTheme.textStyles.body.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                        color = scheme.primary,
                    )
                    MochiButton(
                        onClick = onOpenCloud,
                        style = MochiButtonStyle.Text,
                        enabled = busyFlow == null,
                        minHeight = 36.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text("去连接")
                    }
                }
            }
        }
    }

    if (!eduLoggedIn || !ssoLoggedIn) {
        val pending = buildList {
            if (!eduLoggedIn) add("教务系统")
            if (!ssoLoggedIn) add("学校统一认证")
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = "暂未登录：${pending.joinToString("、")}，可以先点下一步，之后在设置中补登。",
            style = MochiTheme.textStyles.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
internal fun AccountConnectCard(
    icon: String,
    iconBg: Color,
    iconTint: Color,
    title: String,
    subtitle: String,
    done: Boolean,
    doneLabel: String,
    actionLabel: String,
    actionEnabled: Boolean,
    onAction: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.65f), shape)
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            GlyphBadge(
                icon = icon,
                container = iconBg,
                tint = iconTint,
                size = 42.dp,
            )
            Text(
                text = title,
                style = MochiTheme.textStyles.titleMedium.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (done) {
                DoneStatusBadge(label = doneLabel)
            } else {
                MochiButton(
                    onClick = onAction,
                    style = MochiButtonStyle.Tonal,
                    enabled = actionEnabled,
                    minHeight = 44.dp,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) {
                    Text(actionLabel)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MochiTheme.textStyles.body.copy(fontSize = 16.sp, lineHeight = 23.sp),
            color = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DoneStatusBadge(label: String) {
    val scheme = MochiTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LitIcon(
            name = LitIcons.Checkmark,
            tint = scheme.primary,
            size = 18.dp,
        )
        Text(
            text = label,
            style = MochiTheme.textStyles.body.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
            color = scheme.primary,
        )
    }
}

/* ---------------- 坚果云连接弹层（复用既有 WebDAV 流程） ---------------- */

@Composable
internal fun OnboardingDavSheet(
    dav: DavUiState,
    actions: OnboardingActions,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
    LaunchedEffect(Unit) { sheetState.show() }
    var passDraft by remember { mutableStateOf("") }
    var waitingTestResult by remember { mutableStateOf(false) }
    var sawBusy by remember { mutableStateOf(false) }
    val scheme = MochiTheme.colorScheme

    LaunchedEffect(dav.busy, dav.tested, waitingTestResult) {
        if (!waitingTestResult) return@LaunchedEffect
        if (dav.busy) {
            sawBusy = true
            return@LaunchedEffect
        }
        if (!sawBusy) return@LaunchedEffect
        waitingTestResult = false
        sawBusy = false
        if (dav.tested == true) onDismiss()
    }

    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetHeader(
            title = "连接坚果云",
            actions = {
                MochiButton(
                    onClick = onDismiss,
                    style = MochiButtonStyle.Text,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("关闭")
                }
            },
        )
        MochiSheetContent(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MochiListSection(header = "预设") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DavPreset.entries.forEach { preset ->
                        MochiChip(
                            label = preset.label,
                            selected = dav.server == preset.server,
                            onClick = { actions.setDavPreset(preset) },
                        )
                    }
                }
            }
            MochiListSection(footer = "使用坚果云应用密码，不是登录密码。") {
                MochiListTextFieldRow(
                    value = dav.server,
                    onValueChange = actions::setDavServer,
                    label = "服务器",
                    placeholder = "https://dav.jianguoyun.com/dav",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                MochiListTextFieldRow(
                    value = dav.directory,
                    onValueChange = actions::setDavDirectory,
                    label = "目录",
                    placeholder = "/luolit",
                )
                MochiListTextFieldRow(
                    value = dav.user,
                    onValueChange = actions::setDavUser,
                    label = "账号",
                    placeholder = "邮箱",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                MochiListTextFieldRow(
                    value = passDraft,
                    onValueChange = {
                        passDraft = it
                        actions.setDavPassword(it)
                    },
                    label = "应用密码",
                    placeholder = if (dav.hasPassword) "已保存，改了才覆盖" else "在坚果云生成",
                    secure = true,
                )
            }

            dav.message?.takeIf { it.isNotBlank() }?.let { message ->
                Text(
                    text = message,
                    style = MochiTheme.textStyles.footnote,
                    color = if (dav.messageOk) scheme.primary else scheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            MochiButton(
                onClick = {
                    waitingTestResult = true
                    actions.testDav()
                },
                style = MochiButtonStyle.Filled,
                enabled = !dav.busy && dav.configured,
                minHeight = 48.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
            ) {
                if (dav.busy) {
                    MochiActivityIndicator(size = 18.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(dav.busyLabel.ifBlank { "正在连接…" })
                } else {
                    Text("测试并连接")
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}