package com.stuteam.secura.recognize

import org.junit.Assert.assertEquals
import org.junit.Test

class B3ScenarioBenchmarkTest {
    /** A successful run reports results. The B-3 thresholds are reported separately. */
    @Test
    fun reportAdAndMiniGameAccuracy() {
        val resource = requireNotNull(javaClass.getResourceAsStream("/b3-scenarios.tsv"))
        val rows = resource.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.filter { it.isNotBlank() && !it.startsWith("#") }.map(::parseScenario).toList()
        }
        assertEquals(20, rows.map { it.id }.distinct().size)
        assertEquals(mapOf(SceneType.AD to 10, SceneType.MINI_GAME to 10), rows.groupingBy { it.expected }.eachCount())

        val results = rows.map { it to PageRecognizer.recognize(it.snapshot).sceneType }
        println("Sample\tExpected\tActual\tDescription")
        results.forEach { (sample, actual) ->
            println("${sample.id}\t${sample.expected}\t$actual\t${sample.description}")
        }

        val correct = results.count { (sample, actual) -> sample.expected == actual }
        val unknown = results.count { (_, actual) -> actual == SceneType.UNKNOWN }
        val crossErrors = results.count { (sample, actual) ->
            sample.expected != actual && actual in setOf(SceneType.AD, SceneType.MINI_GAME)
        }
        val accuracyPercent = 100 * correct / rows.size
        println("B-3 synthetic benchmark: $correct/${rows.size} ($accuracyPercent%), UNKNOWN=$unknown, cross-errors=$crossErrors")
        println("B-3 thresholds met: ${accuracyPercent >= 85 && crossErrors <= 2}")
    }

    private fun parseScenario(line: String): Scenario {
        val (id, expected, description, controls) = line.split('\t', limit = 4)
        val nodes = controls.split('|').mapIndexed { index, control ->
            val (kind, label) = control.split(':', limit = 2)
            require(kind in setOf("text", "button", "description")) { "Unknown control type: $kind" }
            val top = 32 + index * 96
            PageNode(
                text = if (kind == "description") "" else label,
                desc = if (kind == "description") label else "",
                clickable = kind != "text",
                bounds = ScreenRect(24, top, 280, top + 64)
            )
        }
        return Scenario(id, SceneType.valueOf(expected), description, PageSnapshot("com.example.benchmark", nodes))
    }

    private data class Scenario(
        val id: String,
        val expected: SceneType,
        val description: String,
        val snapshot: PageSnapshot
    )
}
