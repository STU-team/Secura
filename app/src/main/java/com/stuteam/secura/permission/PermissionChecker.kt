package com.stuteam.secura.permission

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.stuteam.secura.access.SecuraAccessibilityService

/** 三项前置能力，缺任何一项引导都无法工作 */
enum class PermissionType {
    OVERLAY,
    ACCESSIBILITY,
    NOTIFICATION
}

object PermissionChecker {

    fun isGranted(context: Context, type: PermissionType): Boolean = when (type) {
        PermissionType.OVERLAY -> Settings.canDrawOverlays(context)
        PermissionType.ACCESSIBILITY -> isAccessibilityEnabled(context)
        PermissionType.NOTIFICATION -> isNotificationGranted(context)
    }

    fun isAllGranted(context: Context): Boolean =
        PermissionType.entries.all { isGranted(context, it) }

    // 只认本应用的无障碍服务，其他服务开启不算数
    private fun isAccessibilityEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val target = ComponentName(context, SecuraAccessibilityService::class.java)
        return enabled.split(':').any { flat ->
            val cn = ComponentName.unflattenFromString(flat)
            cn != null && cn.packageName == target.packageName && cn.className == target.className
        }
    }

    private fun isNotificationGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
}
