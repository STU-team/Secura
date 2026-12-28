package com.stuteam.secura.usageguide

/** A-18 跟练悬浮层的三种窗口触摸与遮罩模式 */
enum class GuideOverlayMode {
    SHIELD_HOLE,
    FREE_PRACTICE,
    RISK_BLOCK;

    companion object {
        fun decide(blocked: Boolean, actionModeName: String?): GuideOverlayMode = when {
            blocked -> RISK_BLOCK
            actionModeName == "SHIELD_OUTSIDE_HOLE" -> SHIELD_HOLE
            else -> FREE_PRACTICE
        }
    }
}
