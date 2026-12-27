package com.stuteam.secura.recognize.usageguide

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.ScreenPoint
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.SliderTrack
import com.stuteam.secura.recognize.usageguide.match.PageStepMatcher
import com.stuteam.secura.recognize.usageguide.model.GuideLoadResult
import com.stuteam.secura.recognize.usageguide.model.UsageGuideLoader
import com.stuteam.secura.recognize.usageguide.outcome.ObservedAction
import com.stuteam.secura.recognize.usageguide.outcome.StepActionEvidence
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcomeEvaluator
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class FontGuideReplayTest(private val id: String, private val case: JsonObject) {
    @Test
    fun replaysAnnotatedSnapshots() {
        val step = guide.steps.single { it.id == case.get("step").asString }
        val before = snapshots.getValue(case.get("before").asString)
        val after = snapshots.getValue(case.get("after").asString)
        val expect = case.getAsJsonObject("expect")
        val result = PageStepMatcher.resolve(guide.id, step, before, screen)
        assertEquals(id, expect.get("blocked")?.asBoolean ?: false, result.blocked)
        assertEquals(id, expect.getAsJsonArray("target")?.rect(), result.targetRect)
        assertEquals(id, expect.getAsJsonArray("start")?.point(), result.actionPoint)
        assertEquals(id, expect.getAsJsonArray("end")?.point(), result.dragEndPoint)
        assertEquals(id, expect.get("sliderStatus")?.asString, result.sliderStatus?.name)

        val click = if (case.get("click")?.asBoolean == true) {
            StepActionEvidence(ObservedAction.CLICK, before.packageName, targetMatched = true)
        } else null
        val outcome = StepOutcomeEvaluator.evaluate(step, before, after, screen, click)
        assertEquals(id, expect.get("outcome").asString, outcome.name)
    }

    companion object {
        private fun resource(path: String) =
            checkNotNull(FontGuideReplayTest::class.java.getResource(path)).readText(Charsets.UTF_8)

        private val guide = (UsageGuideLoader.load("sys_font_size.json", resource("/setting/sys_font_size.json"))
            as GuideLoadResult.Loaded).value
        private val dataset = JsonParser.parseString(resource("/guides/simulated/sys_font_size.json")).asJsonObject
        private val screen = dataset.getAsJsonArray("screen").rect()
        private val snapshots = dataset.getAsJsonObject("snapshots").entrySet().associate { (id, nodes) ->
            id to PageSnapshot(dataset.get("packageName").asString, nodes.asJsonArray.map { node(it.asJsonObject) })
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any>> {
            check(dataset.get("source").asString == "SIMULATED")
            val cases = dataset.getAsJsonArray("cases").map { it.asJsonObject }
            check(cases.isNotEmpty() && cases.map { it.get("id").asString }.toSet().size == cases.size)
            return cases.map { arrayOf(it.get("id").asString, it) }
        }

        private fun node(json: JsonObject): PageNode {
            val range = json.get("range")?.takeUnless { it.isJsonNull }?.asJsonArray
            val track = json.get("track")?.takeUnless { it.isJsonNull }?.asJsonArray
            return PageNode(
                text = json.get("text")?.asString.orEmpty(), desc = "",
                clickable = json.get("clickable")?.asBoolean ?: false,
                bounds = json.getAsJsonArray("bounds").rect(),
                className = json.get("className")?.asString.orEmpty(),
                password = json.get("password")?.asBoolean ?: false,
                rangeMin = range?.get(0)?.asDouble, rangeMax = range?.get(1)?.asDouble,
                rangeCurrent = range?.get(2)?.takeUnless { it.isJsonNull }?.asDouble,
                sliderTrack = track?.let { SliderTrack(it[0].asJsonArray.point(), it[1].asJsonArray.point()) }
            )
        }

        private fun JsonArray.rect() = ScreenRect(this[0].asInt, this[1].asInt, this[2].asInt, this[3].asInt)
        private fun JsonArray.point() = ScreenPoint(this[0].asInt, this[1].asInt)
    }
}
