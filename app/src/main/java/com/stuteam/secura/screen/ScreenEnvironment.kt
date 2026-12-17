package com.stuteam.secura.screen

import org.json.JSONObject

/** 屏幕环境快照，坐标系换算与安全区避让都以这里为准 */
data class ScreenEnvironment(
    val widthPx: Int,
    val heightPx: Int,
    val usableHeightPx: Int,
    val statusBarHeightPx: Int,
    val navBarHeightPx: Int,
    val rotation: Int,
    val densityDpi: Int,
    val landscape: Boolean
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("width", widthPx)
        put("height", heightPx)
        put("usableHeight", usableHeightPx)
        put("statusBar", statusBarHeightPx)
        put("navBar", navBarHeightPx)
        put("rotation", rotation)
        put("densityDpi", densityDpi)
        put("landscape", landscape)
    }
}
