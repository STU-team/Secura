package com.stuteam.secura.permission

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.stuteam.secura.access.SecuraAccessibilityService

/** 无障碍服务用于跟练，悬浮窗及通知根据具体功能单独检查 */
enum class PermissionType {
    OVERLAY,
    ACCESSIBILITY,
    NOTIFICATION
}

object PermissionChecker {

    fun isGranted(context: Context, type: PermissionType): Boolean = when (type) {
        PermissionType.OVERLAY -> Settings.canDrawOverlays(context)
        PermissionType.ACCESSIBILITY -> isAccessibilityEnabled(context)
        PermissionType.NOTIFICATION -> NotificationManagerCompat.from(context).areNotificationsEnabled()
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
}
