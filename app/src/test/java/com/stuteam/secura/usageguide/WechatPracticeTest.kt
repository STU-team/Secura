package com.stuteam.secura.usageguide

import com.stuteam.secura.recognize.*
import com.stuteam.secura.recognize.usageguide.model.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class WechatPracticeTest {
    private fun node(label: String, y: Int = 1210, x: Int = 200, cls: String = "") =
        PageNode(WechatPractice.label(label), "", true, ScreenRect(x,y,x+80,y+72), className = cls)
    private val editor = node("模拟输入", 1450, cls = "android.widget.EditText")
    private fun runStep(id: String, step: Int, vararg nodes: PageNode, acted: Boolean = false): WechatPractice.Frame {
        val file = File("src/main/assets/guides/contact/wx_$id.json")
        val guide = (UsageGuideLoader.load(file.path,file.readText()) as GuideLoadResult.Loaded).value
        return WechatPractice.resolve(guide, step, PageSnapshot(guide.targetPackage,nodes.toList()),
            ScreenRect(0,0,720,1600), acted)
    }

    @Test fun searchRequiresFixedControlsAndDiscardsNames() {
        assertEquals("", WechatPractice.label("模拟联系人"))
        assertEquals("", WechatPractice.label("发送给某人"))
        val search = node("搜索",70,560)
        for (id in WechatPractice.searchCourses) {
            val course = id.removePrefix("wx_")
            assertEquals(search.bounds,runStep(course,1,node("新的朋友",250),node("群聊",350),search).target)
            assertNull(runStep(course,2,node("模拟联系人")).target)
            assertNotNull(runStep(course,2,node("支付"),node("密码")).risk)
        }
    }

    @Test fun voiceCallNeverPointsToVideoOrAcceptsCameraState() {
        val video = node("视频通话")
        val voice = node("语音通话",1340)
        assertNull(runStep("voice_call",3,video,node("拍摄"),node("相册")).target)
        assertEquals(voice.bounds,runStep("voice_call",4,video,voice).target)
        val controls = arrayOf(node("挂断"),node("免提"),node("静音"))
        assertTrue(runStep("voice_call",4,*controls).done)
        assertFalse(runStep("voice_call",4,*controls,node("摄像头")).done)
    }

    @Test fun recordingCancellationNeverConfirms() {
        val hold = node("按住 说话",1450)
        assertEquals(hold.bounds,runStep("voice_message",3,hold).target)
        assertFalse(runStep("voice_message",4,hold,node("松开取消"),acted=true).confirm)
        assertFalse(runStep("voice_message",4,hold).confirm)
        assertTrue(runStep("voice_message",4,hold,acted=true).confirm)
    }

    @Test fun albumAndSendAreDifferentSteps() {
        val album = node("相册")
        assertEquals(album.bounds,runStep("send_photo",3,album,node("拍摄")).target)
        val send = node("发送（1）",1450)
        assertEquals(send.bounds,runStep("send_photo",4,node("预览"),send).target)
        assertFalse(runStep("send_photo",5,editor).confirm)
        assertFalse(runStep("send_photo",5,editor,node("发送失败"),acted=true).confirm)
        assertTrue(runStep("send_photo",5,editor,acted=true).confirm)
    }

    @Test fun locationOffersChoiceAndWaitsForSharingEvidence() {
        val mode = runStep("location",4,node("发送位置"),node("共享实时位置"))
        assertEquals(5,mode.step)
        assertNull(mode.target)
        assertFalse(runStep("location",5,node("共享位置")).done)
        assertTrue(runStep("location",7,node("结束共享")).done)
        assertTrue(runStep("location",6,editor,acted=true).confirm)
    }

    @Test fun forwardOrCollectWaitsForUserChoice() {
        assertEquals(3,runStep("forward_collect",2,editor).step)
        assertEquals(4,runStep("forward_collect",3,node("转发"),node("收藏")).step)
        assertTrue(runStep("forward_collect",4,node("已收藏")).done)
        assertNull(runStep("forward_collect",4,node("选择聊天")).target)
        assertFalse(runStep("forward_collect",6,editor).confirm)
        assertTrue(runStep("forward_collect",6,editor,acted=true).confirm)
    }

    @Test fun newFriendHasSeparateEntryAndNoAutomaticSend() {
        val entry = node("新的朋友",260)
        assertEquals(entry.bounds,runStep("add_friend",0,entry,node("通讯录",1480)).target)
        assertEquals(4,runStep("add_friend",3,node("添加到通讯录")).step)
        assertFalse(runStep("add_friend",4,node("发送")).done)
        assertTrue(runStep("add_friend",5,node("已发送")).done)
    }
}
