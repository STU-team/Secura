package com.stuteam.secura.capture

import com.stuteam.secura.recognize.PageNode as RecognitionNode
import com.stuteam.secura.recognize.PageRecognizer
import com.stuteam.secura.recognize.PageSnapshot as RecognitionSnapshot
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.screen.ScreenEnvironment

internal object SnapshotRecognitionRequester : RecognitionRequester {
    override fun recognize(snapshot: PageSnapshot, screen: ScreenEnvironment) =
        PageRecognizer.recognize(
            RecognitionSnapshot(snapshot.packageName, snapshot.nodes.map { node ->
                val bounds = node.bounds
                RecognitionNode(
                    node.text,
                    node.desc,
                    node.clickable,
                    ScreenRect(bounds.left, bounds.top, bounds.right, bounds.bottom)
                )
            })
        )
}
