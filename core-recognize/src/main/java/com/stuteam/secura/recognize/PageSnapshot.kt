package com.stuteam.secura.recognize

/** packageName 是当前活动页面；各节点的 window 记录各自的来源。 */
data class PageSnapshot(
    val packageName: String,
    val nodes: List<PageNode>,
    val isGameCategory: Boolean = false,
    val systemFontScale: Float? = null,
    val userBrightness: UserBrightness? = null,
    val mediaVolume: MediaVolume? = null,
    // 同一跟练会话中已确认保存的本机相机照片数。无可靠信号时留空。
    val savedCameraPhotoCount: Long? = null,
    // 系统设置实际生效的自动息屏时长。缺失时不能靠弹窗文字推断成功。
    val screenTimeoutMs: Long? = null
)

/** 当前模式对应的用户亮度设置值，不能用随环境变化的屏幕输出值代替。 */
data class UserBrightness(val automatic: Boolean, val value: Double)

/** 媒体流在当前输出端的音量档位与上限，由采集端提供。 */
data class MediaVolume(val level: Int, val maximum: Int, val output: String)

enum class PageWindowType { APPLICATION, SYSTEM, INPUT_METHOD, ACCESSIBILITY_OVERLAY, OTHER }

data class PageWindowSource(
    val id: Int,
    val packageName: String,
    val type: PageWindowType
)

data class PageNode private constructor(
    val text: String,
    val desc: String,
    val clickable: Boolean,
    val bounds: ScreenRect,
    val resourceId: String,
    val parentResourceId: String,
    val className: String,
    val packageName: String,
    val enabled: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val selected: Boolean,
    val scrollable: Boolean,
    val password: Boolean,
    val rangeMin: Double?,
    val rangeMax: Double?,
    val rangeCurrent: Double?,
    val window: PageWindowSource?,
    val sliderTrack: SliderTrack?,
    val containerLabel: String
) {
    init {
        // copy() 也必须遵守这个约束。
        require(!password || (text.isEmpty() && desc.isEmpty())) { "密码节点不能携带文字或描述" }
    }

    companion object {
        operator fun invoke(
            text: String,
            desc: String,
            clickable: Boolean,
            bounds: ScreenRect,
            resourceId: String = "",
            parentResourceId: String = "",
            className: String = "",
            packageName: String = "",
            enabled: Boolean = true,
            checkable: Boolean = false,
            checked: Boolean = false,
            selected: Boolean = false,
            scrollable: Boolean = false,
            password: Boolean = false,
            rangeMin: Double? = null,
            rangeMax: Double? = null,
            rangeCurrent: Double? = null,
            window: PageWindowSource? = null,
            sliderTrack: SliderTrack? = null,
            containerLabel: String = ""
        ): PageNode = PageNode(
            if (password) "" else text,
            if (password) "" else desc,
            clickable, bounds, resourceId, parentResourceId, className, packageName,
            enabled, checkable, checked, selected, scrollable, password,
            rangeMin, rangeMax, rangeCurrent, window, sliderTrack, containerLabel
        )
    }
}

data class ScreenPoint(val x: Int, val y: Int)

/** 可确认的滑块两端，按数值从最小到最大排序，坐标使用屏幕像素。 */
data class SliderTrack(val minimum: ScreenPoint, val maximum: ScreenPoint)

/** 屏幕像素坐标，对应采集端矩形的四条边。 */
data class ScreenRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)
