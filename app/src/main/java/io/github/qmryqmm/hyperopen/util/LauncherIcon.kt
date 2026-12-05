package io.github.qmryqmm.hyperopen.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * 桌面图标显隐控制：通过禁用/启用 manifest 中的 activity-alias 实现，
 * MainActivity 仍保留 MODULE_SETTINGS 入口以便从 LSPosed 恢复。
 * 组件启用状态由 PackageManagerService 持久化，作为唯一状态源。
 */
object LauncherIcon {

    /** 与 AndroidManifest.xml 中 activity-alias 的 name 保持一致。 */
    private const val ALIAS_CLASS = "io.github.qmryqmm.hyperopen.LauncherEntry"

    private fun alias(ctx: Context): ComponentName = ComponentName(ctx.packageName, ALIAS_CLASS)

    /** 判断桌面图标入口当前是否处于隐藏状态。 */
    fun isHidden(ctx: Context): Boolean = try {
        val state = ctx.packageManager.getComponentEnabledSetting(alias(ctx))
        state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
            state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
    } catch (t: Throwable) {
        false
    }

    /** 切换桌面图标显隐；必须携带 DONT_KILL_APP 以免系统修改组件状态后立即杀掉当前进程。 */
    fun setHidden(ctx: Context, hidden: Boolean): Boolean = try {
        val state = if (hidden) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        ctx.packageManager.setComponentEnabledSetting(
            alias(ctx),
            state,
            PackageManager.DONT_KILL_APP,
        )
        true
    } catch (t: Throwable) {
        false
    }
}
