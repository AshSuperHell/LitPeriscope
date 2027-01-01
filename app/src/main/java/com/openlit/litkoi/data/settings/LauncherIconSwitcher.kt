package com.openlit.litkoi.data.settings

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.openlit.litkoi.model.LauncherIcon

//组件全名用 namespace 而非 applicationId，查 PackageManager 再按后缀匹配，避免改名失效。
object LauncherIconSwitcher {

    fun apply(context: Context, icon: LauncherIcon) {
        val components = launcherComponents(context)
        val pm = context.packageManager
        components[icon.alias]?.let { enable(pm, it) }
        components.filterKeys { it != icon.alias }.values.forEach { disable(pm, it) }
    }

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

    //必须带 MATCH_DISABLED_COMPONENTS：被禁用的别名默认查不到，而这里恰恰要把关着的那个也找出来再决定要不要开。
    @SuppressLint("QueryPermissionsNeeded")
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
