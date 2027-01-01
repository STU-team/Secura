package com.stuteam.secura.usageguide

import com.stuteam.secura.capture.ContactSearchIcon
import com.stuteam.secura.recognize.*
import com.stuteam.secura.recognize.usageguide.model.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class VideoPracticeTest {
    private val guide = File("src/main/assets/guides/contact/wx_video_call.json").let {
        (UsageGuideLoader.load(it.path, it.readText()) as GuideLoadResult.Loaded).value
    }
    private val screen = ScreenRect(0, 0, 720, 1600)
    private fun item(text: String, x: Int, y: Int, desc: String = "", cls: String = "") =
        PageNode(text, desc, true, ScreenRect(x,y,x+72,y+72), className = cls)
    private fun frame(current: Int, vararg nodes: PageNode) =
        WechatPractice.resolve(guide,current,PageSnapshot(guide.targetPackage,nodes.toList()),screen)

    @Test fun followsPagesAndKeepsAudioAndVideoSeparate() {
        val contacts = item("通讯录",180,1480)
        val search = item("",560,70,"搜索")
        assertEquals(contacts.bounds,frame(0,contacts,item("微信",20,1480)).target)
        assertEquals(search.bounds,frame(0,item("新的朋友",15,300),search).target)
        val input = item("",18,80, cls="android.widget.EditText")
        assertEquals(2,frame(1,input,item("取消",610,80)).step)
        val editor = item("",100,1460,cls="android.widget.EditText")
        val plus = item("",610,1460,"更多功能按钮")
        val more = item("",610,70,"更多")
        assertNull(frame(2,editor,more).target)
        assertEquals(plus.bounds,frame(2,editor,more,plus).target)
        val video = item("视频通话",160,1210)
        val voice = item("语音通话",160,1310)
        assertEquals(video.bounds,frame(3,editor,plus,video,item("相册",20,1240),item("拍摄",260,1200)).target)
        assertEquals(video.bounds,frame(4,video,voice,item("取消",160,1450)).target)
        assertNull(frame(4,voice).target)
        assertNull(frame(3,video).target)
        assertNull(frame(3,video,video.copy(bounds=voice.bounds),voice).target)
        val hang = item("挂断",310,1300)
        assertFalse(frame(4,hang).done)
        assertFalse(frame(4,hang,item("免提",20,1280)).done)
        assertTrue(frame(4,hang,item("切换摄像头",80,800),item("静音",560,800)).done)
        assertNotNull(frame(4,hang.copy(password=true,text="")).risk)
        assertEquals("", WechatPractice.label("模拟联系人甲"))
        assertEquals("", WechatPractice.label("昨天的视频通话"))
    }

    @Test fun searchIconRejectsPlusDuplicatesAndMissingHandle() {
        val px = IntArray(240 * 120) { 0xffffff }
        fun draw(x: Int, handle: Boolean) {
            for (u in -15..20) for (v in -15..20) {
                if (u*u+v*v in 100..144 || handle && u in 8..18 && kotlin.math.abs(u-v) <= 1)
                    px[(v+43)*240+x+u] = 0
            }
        }
        fun find() = ContactSearchIcon.find(px,240,120,480,60,720)
        draw(185,false)
        for (i in -7..7) {
            px[43*240+185+i] = 0
            px[(43+i)*240+185] = 0
        }
        assertNull(find())
        draw(112,true)
        val result = checkNotNull(find())
        assertTrue(result.left < 598 && result.right > 598 && result.right < 650)
        assertEquals(result,ContactSearchIcon.find(IntArray(px.size) { px[it] xor 0xffffff },240,120,480,60,720))
        draw(45,true)
        assertNull(find())
    }
}
