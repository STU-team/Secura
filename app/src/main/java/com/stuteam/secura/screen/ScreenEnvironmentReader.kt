package com.stuteam.secura.screen

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.view.Surface
import android.view.WindowInsets
import android.view.WindowManager

/** 读取屏幕尺寸与系统栏高度，API 30 走 WindowMetrics，更低版本退回资源高度 */
object ScreenEnvironmentReader {

    fun read(context: Context): ScreenEnvironment {
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val config = context.resources.configuration
        val landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        val rotation = runCatching {
            @Suppress("DEPRECATION")
            manager.defaultDisplay.rotation
        }.getOrDefault(Surface.ROTATION_0)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = manager.currentWindowMetrics
            val insets = metrics.windowInsets
            val statusBar = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
            val navBars = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())
            val navBar = if (landscape) navBars.right + navBars.left else navBars.bottom

            return ScreenEnvironment(
                widthPx = metrics.bounds.width(),
                heightPx = metrics.bounds.height(),
                usableHeightPx = metrics.bounds.height() - statusBar - navBar,
                statusBarHeightPx = statusBar,
                navBarHeightPx = navBar,
                rotation = rotation,
                densityDpi = context.resources.displayMetrics.densityDpi,
                landscape = landscape
            )
        }

        val display = context.resources.displayMetrics
        val statusBar = resourceSize(context, "status_bar_height")
        // 低版本横屏导航栏贴侧边，高度不可信，交给 A-6 按实际窗口再校正
        val navBar = if (landscape) 0 else resourceSize(context, "navigation_bar_height")

        return ScreenEnvironment(
            widthPx = display.widthPixels,
            heightPx = display.heightPixels,
            usableHeightPx = display.heightPixels - statusBar - navBar,
            statusBarHeightPx = statusBar,
            navBarHeightPx = navBar,
            rotation = rotation,
            densityDpi = display.densityDpi,
            landscape = landscape
        )
    }

    private fun resourceSize(context: Context, name: String): Int {
        val id = context.resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    }
}
