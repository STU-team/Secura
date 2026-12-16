package com.stuteam.secura.capture

import com.stuteam.secura.recognize.RecognitionResult
import com.stuteam.secura.screen.ScreenEnvironment
import org.json.JSONArray
import org.json.JSONObject

/** A 调 B 的唯一入口，B-1 完成后由 core-recognize 提供实现注入 */
interface RecognitionRequester {
    fun recognize(snapshot: PageSnapshot, screen: ScreenEnvironment): RecognitionResult?
}

/** B 的结果统一在这里转 JSON，避免为打日志改动 core-recognize */
object RecognitionResultJson {

    fun of(result: RecognitionResult?): JSONObject {
        if (result == null) return JSONObject().put("state", "no-impl")

        return JSONObject().apply {
            put("scene", result.sceneType.name)
            put("risk", result.riskLevel.name)
            put("confidence", result.confidence.toDouble())
            put("title", result.title)
            put("speak", result.speakText)
            put("blocked", result.blocked)
            put("blockReason", result.blockReason ?: "")
            put(
                "steps",
                JSONArray().apply {
                    result.steps.forEach { step ->
                        put(
                            JSONObject().apply {
                                put("i", step.index)
                                put("hint", step.hint)
                                put("rect", step.targetRect?.toJson() ?: JSONArray())
                            }
                        )
                    }
                }
            )
        }
    }
}
