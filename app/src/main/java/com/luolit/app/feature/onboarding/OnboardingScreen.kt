package com.luolit.app.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luolit.app.R
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.model.DavPreset
import com.luolit.app.model.DavUiState
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

/**
 * 首次使用引导四页主流程：
 * 1. 欢迎页（校徽图标 + 欢迎使用洛理Lite + 示例课表）
 * 2. 账号与隐私（三组说明）
 * 3. 连接你的账号（教务、学校统一认证、坚果云同页，一次只开一个流程）
 * 4. 外观预览（原生 LitTheme 整页换色 + 原生 MochiTabBar 玻璃底栏体验）
 */
@Composable
fun OnboardingScreen(
    state: OnboardingUiState,
    actions: OnboardingActions,
    loginReturnTick: Long,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    var davSheetOpen by remember { mutableStateOf(false) }
    // 连接账号页单次只允许打开一个外部登录/网盘流程，防止连点弹出多个页面
    var pendingAccountFlow by remember { mutableStateOf<AccountFlow?>(null) }

    LaunchedEffect(loginReturnTick) {
        if (pendingAccountFlow == AccountFlow.Edu || pendingAccountFlow == AccountFlow.Sso) {
            pendingAccountFlow = null
        }
    }

    LaunchedEffect(state.step) {
        if (state.step != OnboardingStep.Accounts) {
            pendingAccountFlow = null
            davSheetOpen = false
        }
    }

    BackHandler(enabled = state.step.index > 0 && !davSheetOpen) {
        actions.back()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(scheme.background)
            .drawBehind {
                // 还原设计稿右上角柔和主题光晕，随当前主题与色板实时变化
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            scheme.primaryContainer.copy(alpha = 0.36f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.94f, size.height * 0.12f),
                        radius = size.width * 0.85f,
                    ),
                )
            }
            .statusBarsPadding(),
    ) {
        AnimatedContent(
            targetState = state.step,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            transitionSpec = {
                val forward = targetState.index >= initialState.index
                val enterOffset = { width: Int -> if (forward) width / 8 else -width / 8 }
                val exitOffset = { width: Int -> if (forward) -width / 10 else width / 10 }
                (slideInHorizontally(animationSpec = tween(260), initialOffsetX = enterOffset) +
                    fadeIn(animationSpec = tween(240)))
                    .togetherWith(
                        slideOutHorizontally(animationSpec = tween(200), targetOffsetX = exitOffset) +
                            fadeOut(animationSpec = tween(180)),
                    )
            },
            label = "onboarding-step",
        ) { step ->
            val scrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(start = 26.dp, end = 26.dp, top = 10.dp, bottom = 24.dp),
            ) {
                when (step) {
                    OnboardingStep.Welcome -> WelcomePage()
                    OnboardingStep.Privacy -> PrivacyPage(onBack = actions::back)
                    OnboardingStep.Accounts -> AccountsPage(
                        eduLoggedIn = state.eduLoggedIn,
                        ssoLoggedIn = state.ssoLoggedIn,
                        cloudStatus = state.cloudStatus,
                        busyFlow = pendingAccountFlow,
                        onBack = actions::back,
                        onLoginEdu = {
                            if (pendingAccountFlow == null && !davSheetOpen) {
                                pendingAccountFlow = AccountFlow.Edu
                                actions.loginEdu()
                            }
                        },
                        onLoginSso = {
                            if (pendingAccountFlow == null && !davSheetOpen) {
                                pendingAccountFlow = AccountFlow.Sso
                                actions.loginSso()
                            }
                        },
                        onOpenCloud = {
                            if (pendingAccountFlow == null && !davSheetOpen) {
                                pendingAccountFlow = AccountFlow.Cloud
                                davSheetOpen = true
                            }
                        },
                        onSkipCloud = {
                            if (pendingAccountFlow == null && !davSheetOpen) {
                                actions.skipCloud()
                            }
                        },
                    )

                    OnboardingStep.Appearance -> OnboardingAppearancePage(
                        appearance = state.appearance,
                        actions = actions,
                        onBack = actions::back,
                    )
                }
            }
        }

        OnboardingFooter(
            step = state.step,
            canProceed = state.canProceed,
            onPrimaryClick = {
                if (state.step == OnboardingStep.Appearance) {
                    actions.complete()
                } else {
                    actions.next()
                }
            },
        )
    }

    if (davSheetOpen) {
        OnboardingDavSheet(
            dav = state.dav,
            actions = actions,
            onDismiss = {
                davSheetOpen = false
                if (pendingAccountFlow == AccountFlow.Cloud) pendingAccountFlow = null
            },
        )
    }
}

private enum class AccountFlow { Edu, Sso, Cloud }

/* ---------------- 第 1 页：欢迎页 ---------------- */

@Composable
private fun WelcomePage() {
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

/* ---------------- 第 2 页：账号与隐私 ---------------- */

@Composable
private fun PrivacyPage(onBack: () -> Unit) {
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

/* ---------------- 第 3 页：连接你的账号 ---------------- */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountsPage(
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
        text = "两个校园账号各登录一次。",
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
            text = "备份课表、手动添加的考试和设置。换手机后，可以从备份恢复。",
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
                        Text("没有？暂时跳过")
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
}

@Composable
private fun AccountConnectCard(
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
private fun OnboardingDavSheet(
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
                MochiChipGroup(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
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
                MochiListTextFieldRow(
                    value = dav.file,
                    onValueChange = actions::setDavFile,
                    label = "文件名",
                    placeholder = "luolit-sync.json",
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

/* ---------------- 公共基础件：返回按钮 / 图标块 / 底部步骤栏 ---------------- */

@Composable
internal fun OnboardingBackButton(onClick: () -> Unit) {
    val scheme = MochiTheme.colorScheme
    Box(
        modifier = Modifier
            .padding(bottom = 20.dp)
            .size(48.dp)
            .clip(CircleShape)
            .background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.7f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "返回上一步" },
        contentAlignment = Alignment.Center,
    ) {
        LitIcon(
            name = LitIcons.ChevronBack,
            tint = scheme.onSurface,
            size = 20.dp,
        )
    }
}

@Composable
private fun GlyphBadge(
    icon: String,
    container: Color,
    tint: Color,
    size: androidx.compose.ui.unit.Dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(13.dp))
            .background(container),
        contentAlignment = Alignment.Center,
    ) {
        LitIcon(name = icon, tint = tint, size = 21.dp)
    }
}

@Composable
private fun OnboardingFooter(
    step: OnboardingStep,
    canProceed: Boolean,
    onPrimaryClick: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.background.copy(alpha = 0.94f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(scheme.outlineVariant.copy(alpha = 0.55f)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 26.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OnboardingStep.entries.forEach { item ->
                    val active = item == step
                    val dotWidth by animateDpAsState(
                        targetValue = if (active) 16.dp else 6.dp,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "dot-width",
                    )
                    val dotColor by animateColorAsState(
                        targetValue = if (active) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.36f),
                        label = "dot-color",
                    )
                    Box(
                        modifier = Modifier
                            .height(6.dp)
                            .width(dotWidth)
                            .clip(RoundedCornerShape(4.dp))
                            .background(dotColor),
                    )
                }
            }

            MochiButton(
                onClick = onPrimaryClick,
                style = MochiButtonStyle.Filled,
                enabled = canProceed,
                minHeight = 50.dp,
                contentPadding = PaddingValues(horizontal = 20.dp),
            ) {
                Text(if (step == OnboardingStep.Appearance) "开始使用" else "下一步")
                Spacer(Modifier.width(6.dp))
                LitIcon(
                    name = LitIcons.ArrowForward,
                    size = 18.dp,
                )
            }
        }
    }
}

private val TealAccent = Color(0xFF3B9A82)
private val TealIconTint = Color(0xFF18765B)
