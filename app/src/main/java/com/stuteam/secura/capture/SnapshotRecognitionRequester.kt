package com.stuteam.secura.capture

import com.stuteam.secura.recognize.PageNode as RecognitionNode
import com.stuteam.secura.recognize.PageRecognizer
import com.stuteam.secura.recognize.PageSnapshot as RecognitionSnapshot
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.screen.ScreenEnvironment

internal object SnapshotRecognitionRequester : RecognitionRequester {
    override fun recognize(snapshot: PageSnapshot, screen: ScreenEnvironment) =
        PageRecognizer.recognize(snapshot.toRecognitionSnapshot())
}

internal fun PageSnapshot.toRecognitionSnapshot() = RecognitionSnapshot(
    packageName,
    nodes.map { node ->
        val bounds = node.bounds
        RecognitionNode(
            node.text,
            node.desc,
            node.clickable,
            ScreenRect(bounds.left, bounds.top, bounds.right, bounds.bottom),
            resourceId = node.resourceId,
            parentResourceId = node.parentResourceId,
            className = node.className,
            packageName = node.packageName,
            enabled = node.enabled, checkable = node.checkable, checked = node.checked,
            selected = node.selected, scrollable = node.scrollable, password = node.password,
            rangeMin = node.rangeMin, rangeMax = node.rangeMax, rangeCurrent = node.rangeCurrent
        )
    },
    isGameCategory
)
