package com.stuteam.secura.usageguide

import com.stuteam.secura.access.ActionSignalKind
import com.stuteam.secura.access.UserActionSignal
import com.stuteam.secura.flow.usageguide.LessonState
import com.stuteam.secura.recognize.*
import com.stuteam.secura.recognize.usageguide.match.PageStepMatcher
import com.stuteam.secura.recognize.usageguide.model.*
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcome
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcomeEvaluator
import com.stuteam.secura.recognize.usageguide.outcome.StepActionEvidence
import com.stuteam.secura.recognize.usageguide.outcome.ObservedAction
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class BPracticeIntegrationTest {
    private val screen = ScreenRect(0, 0, 720, 1600)
    private val button = ScreenRect(100, 100, 240, 190)
    private fun load(id: String): UsageGuide {
        val file = File("src/main/assets/guides").walkTopDown().single { it.name == "$id.json" }
        return (UsageGuideLoader.load(file.path, file.readText()) as GuideLoadResult.Loaded).value
    }
    private fun page(pkg: String, vararg labels: String) = PageSnapshot(pkg, labels.mapIndexed { i, s ->
        PageNode(s, "", true, button.copy(top = 100 + i*100, bottom = 190 + i*100))
    })
    private fun session(g: UsageGuide): GuideSessionPolicy {
        val p = GuideSessionPolicy("app", g.steps.flatMap { it.page.packages }.toSet())
        assertTrue(p.loadLesson(g))
        p.startFirstStep()
        p.onWindowPackage(g.targetPackage)
        return p
    }
    private fun signal(pkg: String, kind: ActionSignalKind) =
        UserActionSignal(kind, pkg, 1, "Button", "", false, 160, 150, 100L, 1L)

    @Test fun ocrTimeoutDoesNotRetrySameFrameOrAcceptLateResults() {
        val cache = com.stuteam.secura.capture.FrameCache<String>()
        val first = checkNotNull(cache.begin(1))
        assertNull(cache.begin(1))
        cache.expire(first)
        assertFalse(cache.finish(first,"迟到"))
        assertNull(cache.begin(1))
        val second = checkNotNull(cache.begin(2))
        assertTrue(cache.finish(second,"通用"))
        assertEquals("通用",cache.value(2))
        cache.clear()
        assertNull(cache.value(2))
        assertFalse(cache.finish(second,"旧页面"))
    }

    @Test fun launcherProfilesAgreeWithAssets() {
        PracticeApps.courses.forEach { (id, profile) ->
            val g = load(id)
            assertEquals(profile.packages.toSet(), g.steps.flatMap { it.page.packages }.toSet())
            assertTrue(g.targetPackage in profile.packages)
        }
    }

    @Test fun mapRequiresNewPageAndNavigationState() {
        val g = load("map_nav_home")
        val p = session(g)
        fun show(vararg labels: String) = p.onPageSnapshot(page(g.targetPackage, *labels), screen)
        show("路线")
        p.onSignal(signal(g.targetPackage, ActionSignalKind.CLICK))
        show("路线")
        assertEquals(0, p.engine.stepIndex)
        repeat(2) { show("输入终点", "家") }
        assertEquals(1, p.engine.stepIndex)
        repeat(2) { show("开始导航") }
        assertEquals(2, p.engine.stepIndex)
        show("退出导航")
        assertEquals(LessonState.REVIEW, p.engine.state)
    }

    @Test fun finalNavigationStepCanRecoverFromCorrection() {
        val guide = load("map_nav_home")
        val p = session(guide.copy(steps = listOf(guide.steps.last())))
        p.onPageSnapshot(page(guide.targetPackage, "开始导航"), screen)
        p.engine.onOutcome(StepOutcome.WRONG_DIRECTION)
        assertEquals(LessonState.CORRECTING, p.engine.state)
        p.onPageSnapshot(page(guide.targetPackage, "退出导航按钮"), screen)
        assertEquals(LessonState.REVIEW, p.engine.state)
    }

    @Test fun autonomousChoiceRequiresClickAndDestination() {
        val src = load("bus_query")
        val g = src.copy(steps = listOf(src.steps[1]))
        val p = session(g)
        val from = page(g.targetPackage, "附近站点")
        val to = page(g.targetPackage, "开往")
        p.onPageSnapshot(from, screen)
        p.onSignal(signal(g.targetPackage, ActionSignalKind.CONTENT_CHANGED))
        p.onPageSnapshot(to, screen)
        p.goNextManual()
        assertNotEquals(LessonState.REVIEW,p.engine.state)
        p.onPageSnapshot(from, screen)
        p.onSignal(signal(g.targetPackage, ActionSignalKind.CLICK))
        p.onSignal(signal(g.targetPackage, ActionSignalKind.WINDOW_CHANGED))
        p.onPageSnapshot(from, screen)
        p.onPageSnapshot(to, screen)
        assertEquals(LessonState.REVIEW,p.engine.state)
    }

    @Test fun transientQrContentDoesNotSurviveBetweenFrames() {
        val test = page("com.tencent.mm","乘车码","当前城市 例城","SAMPLE-QR-1234","普通消息")
        val kept = TransitLabels.minimize(test)
        assertEquals(listOf("乘车码","当前城市"),kept.nodes.map { it.text })
    }

    @Test fun transitBlocksBeforeSuccessEvenWithoutAmount() {
        val g = load("transit_qr")
        val src = page(g.targetPackage,"发现","我","通讯录")
        for (danger in listOf("充值","免密支付","签约","付款","自动扣款","授权扣款","立即支付","开通支付","确认支付","输入验证码")) {
            val dst = page(g.targetPackage,"发现","小程序",danger)
            val r = PageStepMatcher.resolveEntry(g,dst,screen)
            assertTrue(danger,r?.blocked == true && r.targetRect == null)
            assertEquals(danger,StepOutcome.BLOCKED,StepOutcomeEvaluator.evaluate(g.steps.first(),src,dst,screen))
            val p = session(g)
            p.onPageSnapshot(src,screen)
            p.onPageSnapshot(dst,screen)
            p.goNextManual()
            p.onPageSnapshot(src,screen)
            assertEquals(danger,LessonState.SAFETY_STOPPED,p.engine.state)
        }
        val chat = page(g.targetPackage,"发现","我","通讯录","明天一起吃饭")
        assertTrue(PageStepMatcher.resolveEntry(g,chat,screen)?.targetFound == true)
    }

    @Test fun wechatNewSettingsRejectSectionHeaderAndAdvanceToFont() {
        val g = load("wx_font_size")
        val tabs = com.stuteam.secura.capture.WechatTabs
        val root = page(g.targetPackage, "设置", "通用", "通知", "界面与显示", "朋友权限")
        val filtered = root.copy(nodes = tabs.menuNodes(root.nodes, true))
        val target = PageStepMatcher.resolve(g.id, g.steps[2], filtered, screen)
        assertEquals(root.nodes[3].bounds, target.targetRect)
        val inner = page(g.targetPackage, "界面与显示", "字体大小", "多语言")
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(g.steps[2], filtered, inner, screen))
        assertTrue(PageStepMatcher.resolve(g.id, g.steps[3], inner, screen).targetFound)
        val old = page(g.targetPackage, "设置", "通用")
        assertTrue(PageStepMatcher.resolve(g.id, g.steps[2], old, screen).targetFound)
        assertFalse(PageStepMatcher.resolve(g.id, g.steps[2], old.copy(nodes = tabs.menuNodes(old.nodes,true)), screen).targetFound)
    }

    @Test fun wechatFontCourseWaitsForRealChangeAndConfirmedSave() {
        val g = load("wx_font_size")
        val p = session(g)
        val pkg = g.targetPackage
        fun show(s: PageSnapshot) = repeat(2) { p.onPageSnapshot(s, screen) }
        fun edit(index: Double): PageSnapshot {
            val top = page(pkg, "字体大小", "完成")
            return top.copy(nodes = top.nodes + PageNode("", "", true, ScreenRect(0, 1310, 720, 1450),
                className = "android.widget.SeekBar", rangeMin = 0.0, rangeMax = 6.0, rangeCurrent = index))
        }
        val display = page(pkg, "界面与显示", "字体大小")
        show(page(pkg,"微信","通讯录","发现","我"))
        show(page(pkg,"收藏","设置"))
        show(page(pkg,"设置","界面与显示"))
        show(display)
        show(edit(2.0))
        assertEquals(4, p.engine.stepIndex)
        show(edit(3.0))
        assertEquals(5, p.engine.stepIndex)
        p.onSignal(signal(pkg, ActionSignalKind.CLICK).copy(centerY = 240))
        p.onPageSnapshot(edit(3.0), screen)
        p.onPageSnapshot(page(pkg), screen)
        show(display)
        assertEquals(LessonState.REVIEW, p.engine.state)
    }

    @Test fun missingWechatClickRequiresConfirmationOrRetry() {
        for (retry in listOf(false, true)) {
            val g = load("wx_font_size")
            val p = session(g)
            val pkg = g.targetPackage
            fun show(s: PageSnapshot) = repeat(2) { p.onPageSnapshot(s, screen) }
            val menu = page(pkg, "界面与显示", "字体大小")
            val editor = page(pkg, "字体大小", "完成")
            fun at(value: Double) = editor.copy(nodes = editor.nodes + PageNode("", "", true,
                ScreenRect(0, 1310, 720, 1450), className = "android.widget.SeekBar",
                rangeMin = 0.0, rangeMax = 7.0, rangeCurrent = value))
            show(page(pkg,"微信","通讯录","发现","我"))
            show(page(pkg,"收藏","设置"))
            show(page(pkg,"设置","界面与显示"))
            show(menu)
            show(at(1.0))
            show(at(2.0))
            assertFalse(p.canConfirmManually)
            show(page(pkg))
            assertFalse(p.canConfirmManually)
            show(menu)
            assertTrue(p.confirmWechatSave)
            assertNotEquals(LessonState.REVIEW, p.engine.state)
            if (retry) {
                p.goPrevious()
                assertEquals("wx_font_size_font", p.engine.currentStep?.id)
                assertFalse(p.canConfirmManually)
            } else {
                p.goNextManual()
                assertEquals(LessonState.REVIEW, p.engine.state)
            }
        }
    }

    @Test fun wechatBackIsNotProofOfSaving() {
        val g = load("wx_font_size")
        val edit = page(g.targetPackage, "字体大小", "完成")
        val menu = page(g.targetPackage, "界面与显示", "字体大小")
        val tap = StepActionEvidence(ObservedAction.CLICK, g.targetPackage, true)
        fun result(action: StepActionEvidence?, end: PageSnapshot = menu) =
            StepOutcomeEvaluator.evaluate(g.steps.last(), edit, end, screen, action)
        assertEquals(StepOutcome.WAITING, result(null))
        assertEquals(StepOutcome.WAITING, result(tap.copy(targetMatched = false)))
        assertEquals(StepOutcome.WAITING, result(tap.copy(packageName = "other")))
        assertEquals(StepOutcome.WAITING, result(tap, edit))
        assertEquals(StepOutcome.COMPLETED, result(tap))
    }

    @Test fun wechatFontAcceptsEitherDirectionButNotMissingRange() {
        val g = load("wx_font_size")
        val step = g.steps[4]
        val base = page(g.targetPackage,"字体大小","完成")
        fun at(v: Double?) = base.copy(nodes = base.nodes + PageNode("","",true,button,
            className="android.widget.SeekBar", rangeMin=0.0, rangeMax=5.0, rangeCurrent=v))
        fun result(v: Double?) = StepOutcomeEvaluator.evaluate(step,at(3.0),at(v),screen)
        assertEquals(StepOutcome.WAITING,result(null))
        assertEquals(StepOutcome.WAITING,result(3.0))
        assertEquals(StepOutcome.COMPLETED,result(4.0))
        assertEquals(StepOutcome.COMPLETED,result(2.0))
        assertEquals(StepOutcome.WAITING,result(8.0))
    }

    @Test fun videoDoesNotUseGiftOrWrongAudioRoute() {
        val g = load("video_controls")
        val live = page(g.targetPackage,"直播间","弹幕","粉丝团","暂停","退出直播")
        val r = PageStepMatcher.resolve(g.id,g.steps.first(),live,screen)
        assertNotNull(r.actionHint)
        assertEquals(live.nodes.last().bounds,r.targetRect)
        val base = page(g.targetPackage,"退出全屏")
        fun volume(n: Int, output: String = "speaker") = base.copy(mediaVolume=MediaVolume(n,15,output))
        fun result(n: Int, output: String) =
            StepOutcomeEvaluator.evaluate(g.steps[3],volume(5),volume(n,output),screen)
        assertEquals(StepOutcome.WAITING,result(6,"headphones"))
        assertEquals(StepOutcome.WRONG_DIRECTION,result(4,"speaker"))
        assertEquals(StepOutcome.COMPLETED,result(6,"speaker"))
    }

    @Test fun videoModeDoesNotConfirmPhoto() {
        val g = load("camera_photo")
        val s = page(g.targetPackage,"视频","00:04","停止录像")
        val p = session(g)
        p.onPageSnapshot(s,screen)
        assertEquals(s.nodes.last().bounds,p.engine.resolution?.targetRect)
        assertFalse(p.canConfirmManually)
        p.goNextManual()
        assertEquals(0,p.engine.stepIndex)
        val missing = page(g.targetPackage,"视频","00:04","暂停录像")
        p.onPageSnapshot(missing,screen)
        assertNull(p.engine.resolution?.targetRect)
    }

    @Test fun timeWheelsMustBeDistinctAndInTheSameDialog() {
        val g = load("calendar_remind")
        val s = page(g.targetPackage,"选择时间")
        fun wheel(id: String, left: Int) = PageNode("","",false,ScreenRect(left,500,left+100,850),
            resourceId="android:id/$id",className="android.widget.NumberPicker",scrollable=true)
        fun match(vararg controls: PageNode) = PageStepMatcher.resolve(g.id,g.steps.single { it.id=="set_time" },
            s.copy(nodes=s.nodes+controls),screen)
        assertNotNull(match(wheel("hour",60),wheel("minute",240)).targetRect)
        assertNull(match(wheel("hour",60),wheel("hour",240)).targetRect)
        assertNull(match(wheel("hour",60),wheel("minute",70)).targetRect)
    }

    @Test fun bothHalfCoursesStopBeforeConfirmation() {
        for ((id,label) in mapOf("hospital_register" to "预约信息","utility_bill" to "应缴金额")) {
            val g = load(id)
            val s = page(g.targetPackage,label)
            val r = PageStepMatcher.resolve(id,g.steps.last(),s,screen)
            assertTrue(r.haltForGuardedConfirm)
            assertNull(r.targetRect)
            assertEquals(StepOutcome.STOP_BEFORE_CONFIRM,StepOutcomeEvaluator.evaluate(g.steps.last(),s,s,screen))
        }
    }

    @Test fun busPreselectedStationNeedsClickAndNewArrivalEvidence() {
        val guide = load("bus_query")
        val g = guide.copy(steps = listOf(guide.steps.last()))
        val p = session(g)
        fun show(station: String, status: String = "此线路暂无有信号的车辆") {
            val src = page(g.targetPackage, "换向", station, status, station)
            val row = src.nodes.last().copy(bounds = ScreenRect(160, 550, 194, 770))
            p.onPageSnapshot(src.copy(nodes = src.nodes.dropLast(1) + row), screen)
        }
        show("甲站")
        show("乙站")
        assertNotEquals(LessonState.REVIEW, p.engine.state)
        p.onSignal(signal(g.targetPackage, ActionSignalKind.CLICK))
        show("甲站", "等待首站发车")
        assertNotEquals(LessonState.REVIEW, p.engine.state)
        show("乙站", "17站24.5公里")
        assertEquals(LessonState.REVIEW, p.engine.state)
    }

    @Test fun emptyWechatTreeCannotAdvanceOrSuggestBlindClicks() {
        for (id in listOf("wx_font_size", "transit_qr")) {
            val g = load(id)
            val p = session(g)
            p.onPageSnapshot(page(g.targetPackage), screen)
            assertNull(p.engine.resolution?.targetRect)
            assertEquals("微信页面暂时读不到，请返回后重试", p.recoveryMessage)
            p.goNextManual()
            assertEquals(0, p.engine.stepIndex)
        }
    }

    @Test fun recorderUsesControlsNotFileNamesAndRejectsCancel() {
        val g = load("recorder_note")
        val p = session(g)
        fun capture(id: String, desc: String = ""): PageSnapshot {
            val src = page(g.targetPackage, "私人文件名", "保存")
            return RecorderControls.minimize(src.copy(nodes = listOf(
                src.nodes.first().copy(resourceId = "com.coloros.soundrecorder:id/$id", desc = desc),
                src.nodes.last()
            ))).also { assertTrue(it.nodes.all { n -> n.text.isEmpty() }) }
        }
        p.onPageSnapshot(capture("middle_control", "开始录音"), screen)
        p.onSignal(signal(g.targetPackage, ActionSignalKind.SCROLL))
        p.onPageSnapshot(capture("middle_control", "开始录音"), screen)
        assertEquals(LessonState.WAITING_ACTION, p.engine.state)
        repeat(2) { p.onPageSnapshot(capture("right_stop_control", "完成"), screen) }
        repeat(2) { p.onPageSnapshot(capture("menu_save", "保存"), screen) }
        assertEquals(2, p.engine.stepIndex)
        p.onPageSnapshot(capture("list_item_content"), screen)
        assertNotEquals(LessonState.REVIEW, p.engine.state)
        p.onPageSnapshot(capture("menu_save", "保存"), screen)
        p.onSignal(signal(g.targetPackage, ActionSignalKind.CLICK))
        p.onSignal(signal(g.targetPackage, ActionSignalKind.SCROLL))
        p.onPageSnapshot(capture("list_item_content"), screen)
        assertEquals(LessonState.REVIEW, p.engine.state)
    }

    @Test fun recorderRequiresStopThenSave() {
        val g = load("recorder_note")
        val p = session(g)
        fun show(vararg labels: String) = p.onPageSnapshot(page(g.targetPackage,*labels),screen)
        show("录音机","开始录音")
        repeat(2) { show("停止录音","暂停录音") }
        repeat(2) { show("保存录音","保存") }
        assertEquals(2,p.engine.stepIndex)
        show("已保存")
        assertEquals(LessonState.REVIEW,p.engine.state)
    }
}
