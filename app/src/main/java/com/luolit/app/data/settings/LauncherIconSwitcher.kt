package com.luolit.app.data.settings

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.luolit.app.model.LauncherIcon

/**
 * 切换桌面图标：启用选中的 `activity-alias`，禁用其余。
 *
 * ## 为什么组件名要去 PackageManager 查，不能自己拼
 *
 * 别名的全名用的是 **namespace**（`com.luolit.app.IconDefault`），不是 applicationId
 * （`com.luolit.lite`）。用 `context.packageName` 拼出来的组件名根本不存在，
 * `setComponentEnabledSetting` 会静默失败或抛 `NameNotFoundException`。
 * 所以这里按 `MAIN/LAUNCHER` 查一次，再用后缀匹配 —— namespace 以后再改也不会坏。
 *
 * ## 为什么用 DONT_KILL_APP
 *
 * 不带这个标记，切换图标会把当前进程杀掉 —— 用户正在设置页里，页面会闪退。
 *
 * ## 为什么需要 [sync]
 *
 * 应用更新会把 activity-alias 的启用状态重置回 manifest 里的默认值。不重新对齐的话，
 * 用户选了旧图标、更新一次又变回新图标，而设置页还写着「旧版校园」。
 */
object LauncherIconSwitcher {

    fun apply(context: Context, icon: LauncherIcon) {
        val components = launcherComponents(context)
        val pm = context.packageManager
        // 先开新的、再关旧的：中间不会出现一个图标都没有的瞬间
        components[icon.alias]?.let { enable(pm, it) }
        components.filterKeys { it != icon.alias }.values.forEach { disable(pm, it) }
    }

    /** 启动时把别名状态对齐到磁盘上的选择；已经一致就什么都不做。 */
    fun sync(context: Context, icon: LauncherIcon) {
        val components = launcherComponents(context)
        val pm = context.packageManager
        val mismatch = components.any { (alias, component) ->
            val expected = if (alias == icon.alias) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            pm.getComponentEnabledSetting(component) != expected
        }
        if (mismatch) apply(context, icon)
    }

    /**
     * 本包所有桌面入口，按别名（`IconDefault` / `IconLegacy`）索引。
     *
     * 必须带 `MATCH_DISABLED_COMPONENTS`：被禁用的别名默认查不到，而这里恰恰要把
     * 关着的那个也找出来再决定要不要开。
     */
    @SuppressLint("QueryPermissionsNeeded") // 查的是本包自己的 activity-alias，不受包可见性限制
    private fun launcherComponents(context: Context): Map<String, ComponentName> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(context.packageName)
        return context.packageManager
            .queryIntentActivities(intent, PackageManager.MATCH_DISABLED_COMPONENTS)
            .mapNotNull { info ->
                val activity = info.activityInfo ?: return@mapNotNull null
                val alias = LauncherIcon.entries.firstOrNull { activity.name.endsWith(".${it.alias}") }
                    ?: return@mapNotNull null
                alias.alias to ComponentName(activity.packageName, activity.name)
            }
            .toMap()
    }

    private fun enable(pm: PackageManager, component: ComponentName) =
        pm.setComponentEnabledSetting(
            component,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )

    private fun disable(pm: PackageManager, component: ComponentName) =
        pm.setComponentEnabledSetting(
            component,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
}
