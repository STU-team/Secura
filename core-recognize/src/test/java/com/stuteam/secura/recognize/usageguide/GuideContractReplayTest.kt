package com.stuteam.secura.recognize.usageguide

import com.google.gson.JsonParser
import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.match.PageStepMatcher
import com.stuteam.secura.recognize.usageguide.model.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** 由 JSON 约束生成的结构检查，不是人工标注的准确率样本。 */
class GuideContractReplayTest {
    private val root = File("../app/src/main/assets/guides")
    private val guides = root.walkTopDown().filter { it.extension == "json" && it.name != "catalog.json" }
        .map { (UsageGuideLoader.load(it.relativeTo(root).invariantSeparatorsPath, it.readText())
            as GuideLoadResult.Loaded).value }.sortedBy { it.id }.toList()

    private fun element(s: TargetSelector, r: ScreenRect) = PageNode(
        s.texts.firstOrNull().orEmpty(), s.descs.firstOrNull().orEmpty(), true, r,
        s.resourceIds.firstOrNull().orEmpty(), s.parentResourceIds.firstOrNull().orEmpty(),
        s.classNames.firstOrNull().orEmpty(), checkable = true,
        containerLabel = s.containerLabels.firstOrNull().orEmpty()
    )

    @Test fun redactedRealmeRecentTasks() {
        val src = checkNotNull(javaClass.getResource("/guides/realme/recents.json"))
        val data = JsonParser.parseString(src.readText()).asJsonObject
        val course = guides.single { it.id == data["guide"].asString }
        fun rect(a: com.google.gson.JsonArray) = ScreenRect(a[0].asInt,a[1].asInt,a[2].asInt,a[3].asInt)
        val screen = rect(data.getAsJsonArray("screen"))
        val control = data.getAsJsonObject("control")
        val target = rect(control.getAsJsonArray("bounds"))
        val node = PageNode("",control["description"].asString,true,target,control["resourceId"].asString)
        // 仅记录父控件存在，未采集它的精确边界。用目标矩形代替，不用它计算期望值。
        val panel = PageNode("","",false,target,data["requiredId"].asString)
        val page = PageSnapshot(data["package"].asString,listOf(node,panel))
        assertEquals(target,PageStepMatcher.resolveEntry(course,page,screen)?.targetRect)
        assertNull(PageStepMatcher.resolveEntry(course,page.copy(nodes=listOf(node)),screen))
    }

    @Test fun allCourses() {
        val ids = JsonParser.parseString(File(root, "catalog.json").readText()).asJsonObject
            .getAsJsonArray("guides").map { it.asJsonObject.get("id").asString }
        assertEquals(ids.sorted(), guides.map { it.id })
        val report = File("build/reports/guide-contract.csv")
        checkNotNull(report.parentFile).mkdirs()
        val rows = mutableListOf("source,course,step,positive,negative,wrong,unknown,falsePositive,p95us")
        val failures = mutableListOf<String>()
        for (g in guides) for (s in g.steps) {
            if (g.mode == TeachingMode.KNOWLEDGE) {
                assertNull(PageStepMatcher.resolveEntry(g, PageSnapshot(g.targetPackage, emptyList()), ScreenRect(0,0,720,1600)))
                rows += "SIMULATED,${g.id},${s.id},0,0,0,0,0,NA"
                continue
            }
            var wrong = 0
            var unknown = 0
            var falsePositive = 0
            val times = mutableListOf<Long>()
            val count = if (g.wave == GuideWave.P0) 8 else 5
            val neg = if (g.wave == GuideWave.P0) 5 else 3
            repeat(count) { i ->
                val w = listOf(720,1080,1440,540,800,1080,1200,720)[i]
                val h = listOf(1600,2400,3120,960,1280,1920,1920,1280)[i]
                val screen = ScreenRect(0, 0, w, h)
                fun bounds(t: TargetSelector?, offset: Int = 0): ScreenRect {
                    val region = t?.regionHint?.name.orEmpty()
                    val x = when { "LEFT" in region -> w/6; "RIGHT" in region -> 5*w/6; else -> w/2 }
                    val y = when { "TOP" in region -> h/6; "BOTTOM" in region -> 5*h/6; else -> h/2 }
                    return ScreenRect(x-30, y-21+offset, x+30, y+21+offset)
                }
                val target = s.targets.firstOrNull()
                val rect = bounds(target)
                val controls = mutableListOf<PageNode>()
                if (target != null) controls += element(target, rect)
                s.page.requiredTargets.forEachIndexed { n, t ->
                    if (com.stuteam.secura.recognize.usageguide.match.TargetLocator.locate(
                            listOf(t), controls, screen) != null) return@forEachIndexed
                    controls += element(t, bounds(t, 50*(n+1)))
                }
                val labels = (s.page.allTexts + s.page.anyTexts.take(1) + s.page.anyMarkers.take(1)).distinct()
                labels.filterNot { label -> controls.any { label in it.text || label in it.desc } }.forEachIndexed { n, label ->
                    controls += PageNode(label,"",false,ScreenRect(15,50+n*35,230,80+n*35))
                }
                if (controls.isEmpty()) controls += PageNode("普通页面","",false,rect)
                val page = PageSnapshot(s.page.packages.first(), if (i%2 == 0) controls else controls.reversed())
                val start = System.nanoTime()
                val r = PageStepMatcher.resolve(g.id, s, page, screen)
                times += (System.nanoTime()-start)/1000
                when {
                    r.blocked || !r.pageMatched || target != null && !r.targetFound -> unknown++
                    r.targetRect != (if (target == null) null else rect) -> wrong++
                }
                if (i < neg) {
                    val confuse = when (i) {
                        0 -> page.copy(packageName = "other.app")
                        1 -> page.copy(nodes = page.nodes + PageNode("确认付款","",true,rect))
                        2 -> page.copy(nodes = page.nodes.map { it.copy(bounds = ScreenRect(w,h,w+60,h+80)) })
                        3 -> page.copy(nodes = page.nodes + PageNode("","",false,rect,password=true))
                        else -> page.copy(nodes = page.nodes.map { it.copy(packageName = "other.app") })
                    }
                    val bad = PageStepMatcher.resolve(g.id,s,confuse,screen)
                    if (bad.targetFound || bad.targetRect != null || bad.pageMatched) falsePositive++
                }
            }
            if (wrong + unknown + falsePositive > 0) failures += "${g.id}/${s.id} wrong=$wrong unknown=$unknown false=$falsePositive"
            rows += "SIMULATED,${g.id},${s.id},$count,$neg,$wrong,$unknown,$falsePositive,${times.maxOrNull()}"
        }
        report.writeText(rows.joinToString("\n", postfix = "\n"))
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }
}
