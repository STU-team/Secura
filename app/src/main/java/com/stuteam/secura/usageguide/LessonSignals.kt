package com.stuteam.secura.usageguide

import com.stuteam.secura.access.ActionSignalKind
import com.stuteam.secura.access.UserActionSignal
import com.stuteam.secura.flow.usageguide.CoreActionSignal
import com.stuteam.secura.flow.usageguide.CoreSignalKind

// 判定只用位置和动作，不转发界面文字。
internal fun UserActionSignal.forLesson(): CoreActionSignal {
    val outside = kind == ActionSignalKind.SHIELD_OUTSIDE_TOUCH
    return CoreActionSignal(
        kind = CoreSignalKind.valueOf(kind.name),
        packageName = if (outside) "" else packageName,
        windowId = windowId,
        passwordField = passwordField,
        centerX = centerX, centerY = centerY,
        eventTimeMs = eventTimeMs, latencyMs = latencyMs,
        targetRectMatched = if (outside) false else null
    )
}
