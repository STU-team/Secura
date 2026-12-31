package com.stuteam.secura.usageguide

/** 只向已适配的包发启动请求。最近任务由用户手动唤出。 */
internal object PracticeApps {
    data class Profile(val name: String, val packages: List<String>, val preparation: String, val manual: Boolean = false)

    private val map = listOf("com.autonavi.minimap")
    private val wechat = listOf("com.tencent.mm")
    val courses = mapOf(
        "camera_photo" to Profile("相机", listOf("com.oppo.camera"),
            "站稳后拍照。确认照片保存后点下一步，再点缩略图。切到视频可练习录像，回到照片继续本课。"),
        "wx_font_size" to Profile("微信", wechat, "先回到微信首页，再从「我」开始。"),
        "sys_background_clean" to Profile("最近任务", listOf("com.oppo.launcher"),
            "先保存工作。开始后从屏幕底部上滑并停住，或按最近任务键。清除会关闭多个应用。", true),
        "map_nav_home" to Profile("高德地图", map, "已存地址可直接点「家」。临时路线请点「输入终点」。请停稳后练习。"),
        "bus_query" to Profile("高德地图", map, "先想好要坐的线路和下车站，留意行车方向。"),
        "transit_qr" to Profile("微信", wechat, "只练习已开通的官方乘车码。先核对城市，不要把码发给别人。"),
        "video_controls" to Profile("抖音", listOf("com.ss.android.ugc.aweme"),
            "请选有全屏按钮的普通视频，先把音量调低。遇到直播，先退出直播。"),
        "recorder_note" to Profile("录音机", listOf("com.coloros.soundrecorder", "com.android.soundrecorder"),
            "先征得同意，用一句普通的话练习。录音权限由您自己决定。")
    )
}
