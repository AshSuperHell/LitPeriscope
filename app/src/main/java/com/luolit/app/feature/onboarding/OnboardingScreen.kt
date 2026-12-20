package com.luolit.app.feature.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 首次使用引导五页主流程：
 * 1. 欢迎页（校徽图标 + 欢迎使用洛理Lite + 示例课表）
 * 2. 账号与隐私（三组说明）
 * 3. 连接你的账号（教务、学校统一认证与坚果云均可跳过，之后在设置里补登/连接）
 * 4. 后台保活（开关 + 电池优化白名单、后台耗电管理与精确闹钟快捷跳转，建议但不强制）
 * 5. 外观预览（原生 LitTheme 整页换色 + 原生 MochiTabBar 玻璃底栏体验）
 */
@Composable
fun OnboardingScreen(
    state: OnboardingUiState,
    actions: OnboardingActions,
    loginReturnTick: Long,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    val context = LocalContext.current
    var davSheetOpen by remember { mutableStateOf(false) }
    // 连接账号页单次只允许打开一个外部登录/网盘流程，防止连点弹出多个页面
    var pendingAccountFlow by remember { mutableStateOf<AccountFlow?>(null) }
    var askedNotificationPermission by remember { mutableStateOf(false) }
    var pendingEnableCheckinReminder by remember { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) askedNotificationPermission = true
        if (pendingEnableCheckinReminder) {
            pendingEnableCheckinReminder = false
            actions.setCheckinReminder(true)
        }
        actions.refreshNotifyHealth()
    }
    val hasNotificationPermission: () -> Boolean = {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
    }
    val onRequestNotificationPermission: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasNotificationPermission() &&
            !askedNotificationPermission
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            actions.openNotificationSettings()
        }
    }
    val onSetCheckinReminder: (Boolean) -> Unit = { on ->
        if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission() && !askedNotificationPermission) {
            pendingEnableCheckinReminder = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            actions.setCheckinReminder(on)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (state.step == OnboardingStep.KeepAlive) {
            actions.refreshNotifyHealth()
        }
    }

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

                    OnboardingStep.KeepAlive -> KeepAlivePage(
                        notify = state.notify,
                        onBack = actions::back,
                        onSetKeepAlive = actions::setKeepAlive,
                        onSetCheckinReminder = onSetCheckinReminder,
                        onOpenNotificationSettings = onRequestNotificationPermission,
                        onOpenBatterySettings = actions::openBatterySettings,
                        onOpenExactAlarmSettings = actions::openExactAlarmSettings,
                        onOpenBackgroundPowerSettings = actions::openBackgroundPowerSettings,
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
            primaryEnabled = state.canProceed,
            onPrimaryClick = {
                if (!state.canProceed) return@OnboardingFooter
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

internal enum class AccountFlow { Edu, Sso, Cloud }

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
internal fun GlyphBadge(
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
    primaryEnabled: Boolean,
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
                enabled = primaryEnabled,
                style = MochiButtonStyle.Filled,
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

internal val TealAccent = Color(0xFF3B9A82)
internal val TealIconTint = Color(0xFF18765B)