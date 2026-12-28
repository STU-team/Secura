package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.RegionHint

/**
 * C-18 恢复动作。所有动作都只是“提示用户自己操作”，策略绝不产生点击坐标或自动点击。
 */
enum class RecoveryAction {
    /** 当前就在引导路径上、目标可定位（或本步无需目标），无需恢复 */
    ON_TRACK,

    /** 页面正确但目标在屏外/列表未滚动到：提示用户自己滑动查找 */
    SCROLL_TO_FIND,

    /** 走丢到非目标页：提示用户自己点页面返回或系统返回 */
    GO_BACK_HINT,

    /** 连续多次返回仍回不到引导路径：停止盲目循环，建议从本课当前步骤重新开始 */
    RESTART_FROM_STEP,

    /** 完全无法识别且无历史路径：给安全退出路径（退出练习/回桌面），不碰陌生按钮 */
    SAFE_EXIT_HINT
}

/**
 * 滚动方向，统一用“手指移动方向”表达，文案再翻译成老人熟悉的“向上滑/向下滑”。
 */
enum class ScrollDirection {
    /** 手指向上滑，列表向下滚动，露出下方内容 */
    UP,

    /** 手指向下滑，露出上方内容 */
    DOWN,

    /** 手指向左滑，露出右侧内容 */
    LEFT,

    /** 手指向右滑，露出左侧内容 */
    RIGHT,

    /** 纵向列表但不确定方向：提示上下滑动找一找 */
    VERTICAL_ANY,

    /** 横向列表但不确定方向：提示左右滑动找一找 */
    HORIZONTAL_ANY
}

/**
 * A-21/B-16 抽取的页面事实快照。策略不直接读 PageSnapshot 或无障碍节点，
 * 以保持纯 Kotlin 可单测，并与 B 的识别实现解耦。
 *
 * @param currentPackage 当前前台包名；null/空白表示无法识别
 * @param onGuidePage B 判定当前是否匹配本步骤的页面条件
 * @param targetFound B-16 是否定位到目标控件
 * @param targetRect 目标矩形；空矩形/非法矩形一律不得用于高亮
 * @param targetSearchExhausted 本轮定位是否已确认“当前屏确实没有目标”（避免刚进页面就催滑动）
 * @param stepHasNoTarget 本步是否本来就没有目标控件（如认知课、纯输入自述）
 * @param pageUnknown 是否完全 UNKNOWN（包名不可识别且无任何页面匹配）
 * @param suggestedScroll A/B 基于节点位置算出的滚动方向，优先级高于 [regionHint]
 * @param regionHint 步骤声明的目标方位，用于推断滚动方向
 * @param history 最近访问路径（只允许包名、是否引导页、步骤短标题/应用名；禁止页面文本与聊天内容）
 * @param stepIndex 当前步骤 0-based 序号
 */
data class RecoverySnapshot(
    val currentPackage: String? = null,
    val onGuidePage: Boolean = false,
    val targetFound: Boolean = false,
    val targetRect: ScreenRect? = null,
    val targetSearchExhausted: Boolean = false,
    val stepHasNoTarget: Boolean = false,
    val pageUnknown: Boolean = false,
    val suggestedScroll: ScrollDirection? = null,
    val regionHint: RegionHint? = null,
    val history: List<PathEntry> = emptyList(),
    val stepIndex: Int = 0
)

/**
 * 历史路径条目。[label] 只能是应用名或步骤短标题，不得是页面正文/聊天内容（C-23 隐私要求）。
 */
data class PathEntry(
    val packageName: String,
    val onGuidePath: Boolean,
    val label: String? = null
)

/**
 * 恢复决策。
 *
 * @param autoClick 恒为 false：任何恢复策略都不自动点击陌生按钮
 * @param targetRect 仅 [RecoveryAction.ON_TRACK] 且矩形合法时非空；恢复类决策恒为 null（空矩形绝不画误导高亮）
 * @param restartStepIndex [RecoveryAction.RESTART_FROM_STEP] 时建议重练的步骤 0-based 序号
 * @param consecutiveBackFailures 截至本次连续“返回仍未回到路径”的次数
 */
data class RecoveryDecision(
    val action: RecoveryAction,
    val message: String,
    val scrollDirection: ScrollDirection? = null,
    val targetRect: ScreenRect? = null,
    val autoClick: Boolean = false,
    val restartStepIndex: Int? = null,
    val consecutiveBackFailures: Int = 0
)

/**
 * C-18 走丢恢复策略（纯 Kotlin，无 Android 依赖）。
 *
 * 三条铁律（分工完成标准）：
 * 1. 不自动点击任何按钮，只给“请您自己点返回/滑动/退出”的指引；
 * 2. 连续 [maxConsecutiveBackFailures] 次返回仍回不到引导路径，停止盲目循环，建议从当前步骤重来；
 * 3. 空矩形/非法矩形绝不返回给渲染层画高亮。
 *
 * 页面超时（B 的 step.timeoutMs）与“走丢”区分：页面加载慢由 A-21 等待，本策略只在明确
 * 页面不匹配或目标持续缺失时给恢复指引。
 */
object RecoveryPolicy {

    const val MAX_CONSECUTIVE_BACK_FAILURES = 3

    fun evaluate(
        snapshot: RecoverySnapshot,
        consecutiveBackFailures: Int = 0
    ): RecoveryDecision {
        val validRect = snapshot.targetRect?.takeIf { it.isValid() }

        // 1. 仍在引导页面：优先处理“目标在屏外”，否则视为正常等待/进行中。
        if (snapshot.onGuidePage) {
            if (snapshot.targetFound && validRect != null) {
                return RecoveryDecision(
                    action = RecoveryAction.ON_TRACK,
                    message = "",
                    targetRect = validRect,
                    consecutiveBackFailures = 0
                )
            }
            if (snapshot.targetFound && validRect == null) {
                // 定位到了但矩形非法：不画框，也不催滚动，等下一轮 B 修正坐标。
                return RecoveryDecision(
                    action = RecoveryAction.ON_TRACK,
                    message = "",
                    consecutiveBackFailures = 0
                )
            }
            if (!snapshot.targetFound && snapshot.targetSearchExhausted && !snapshot.stepHasNoTarget) {
                val direction = snapshot.suggestedScroll ?: inferScrollDirection(snapshot.regionHint)
                return RecoveryDecision(
                    action = RecoveryAction.SCROLL_TO_FIND,
                    message = scrollMessage(direction),
                    scrollDirection = direction,
                    consecutiveBackFailures = consecutiveBackFailures
                )
            }
            // 页面正确但目标尚未定位/本步无目标：不打扰、不计数。
            return RecoveryDecision(
                action = RecoveryAction.ON_TRACK,
                message = "",
                consecutiveBackFailures = consecutiveBackFailures
            )
        }

        // 2. 完全 UNKNOWN 且没有任何可返回的引导路径：给安全退出，不碰陌生按钮。
        val hasGuideHistory = snapshot.history.any { it.onGuidePath }
        if ((snapshot.pageUnknown || snapshot.currentPackage.isNullOrBlank()) && !hasGuideHistory) {
            return RecoveryDecision(
                action = RecoveryAction.SAFE_EXIT_HINT,
                message = "这个页面安引不认识，先点“退出练习”，或按 Home 键回桌面再打开",
                consecutiveBackFailures = consecutiveBackFailures
            )
        }

        // 3. 连续多次返回仍回不到路径：停止盲目循环，建议从当前步骤重练。
        //    入参 consecutiveBackFailures 是“此前已失败次数”，本次仍走丢即第 failures+1 次。
        if (consecutiveBackFailures + 1 >= MAX_CONSECUTIVE_BACK_FAILURES) {
            val stepNumber = snapshot.stepIndex + 1
            return RecoveryDecision(
                action = RecoveryAction.RESTART_FROM_STEP,
                message = "先别一直点返回了，退出后从第 $stepNumber 步重新开始",
                restartStepIndex = snapshot.stepIndex,
                consecutiveBackFailures = MAX_CONSECUTIVE_BACK_FAILURES
            )
        }

        // 4. 一般走丢：提示用户自己返回，目的地取最近一个引导路径条目。
        val destination = snapshot.history
            .lastOrNull { it.onGuidePath }
            ?.let { it.label?.takeIf { label -> label.isNotBlank() } ?: AppNames.display(it.packageName) }
            ?: "上一页"
        return RecoveryDecision(
            action = RecoveryAction.GO_BACK_HINT,
            message = "这里不是这一步，点左上角返回，或按系统返回键，回到$destination",
            consecutiveBackFailures = consecutiveBackFailures + 1
        )
    }

    /** 依据步骤声明的目标方位推断手指滑动方向；方位不明确时给纵向通用提示。 */
    fun inferScrollDirection(hint: RegionHint?): ScrollDirection = when (hint) {
        RegionHint.BOTTOM, RegionHint.BOTTOM_LEFT, RegionHint.BOTTOM_RIGHT ->
            ScrollDirection.UP
        RegionHint.TOP, RegionHint.TOP_LEFT, RegionHint.TOP_RIGHT ->
            ScrollDirection.DOWN
        RegionHint.RIGHT -> ScrollDirection.LEFT
        RegionHint.LEFT -> ScrollDirection.RIGHT
        RegionHint.CENTER -> ScrollDirection.VERTICAL_ANY
        null -> ScrollDirection.VERTICAL_ANY
    }

    private fun scrollMessage(direction: ScrollDirection): String = when (direction) {
        ScrollDirection.UP -> "用手指向上滑，找下面的内容"
        ScrollDirection.DOWN -> "用手指向下滑，找上面的内容"
        ScrollDirection.LEFT -> "用手指向左滑，找右边的内容"
        ScrollDirection.RIGHT -> "用手指向右滑，找左边的内容"
        ScrollDirection.VERTICAL_ANY -> "上下滑动列表，找一找目标"
        ScrollDirection.HORIZONTAL_ANY -> "左右滑动，找一找目标"
    }

    private fun ScreenRect.isValid(): Boolean = right > left && bottom > top

    /** 常见应用包名→老人能懂的名字；未知包名不把裸包名念给用户。 */
    object AppNames {
        private val known = mapOf(
            "com.tencent.mm" to "微信",
            "com.android.settings" to "系统设置",
            "com.android.dialer" to "电话",
            "com.google.android.dialer" to "电话",
            "com.android.contacts" to "通讯录",
            "com.android.mms" to "信息",
            "com.android.camera" to "相机",
            "com.google.android.GoogleCamera" to "相机",
            "com.android.launcher3" to "桌面",
            "com.miui.home" to "桌面",
            "com.huawei.android.launcher" to "桌面",
            "com.oppo.launcher" to "桌面",
            "com.bbk.launcher2" to "桌面"
        )

        fun display(packageName: String?): String =
            packageName?.let { known[it] } ?: "上一页"
    }
}

/**
 * 有状态恢复会话：维护“连续返回失败次数”，回到引导路径或换步时清零，
 * 达到阈值后保持 RESTART 建议，避免在返回/重启之间反复横跳。
 * 纯 Kotlin，时间无关（恢复策略不做计时，超时由 A-21 控制）。
 */
class RecoverySession(
    private val policy: RecoveryPolicy = RecoveryPolicy
) {
    private var backFailures = 0
    private var currentStepId: String? = null

    fun evaluate(snapshot: RecoverySnapshot, stepId: String? = null): RecoveryDecision {
        if (stepId != null && stepId != currentStepId) {
            currentStepId = stepId
            backFailures = 0
        }
        val decision = policy.evaluate(snapshot, backFailures)
        when (decision.action) {
            RecoveryAction.ON_TRACK -> backFailures = 0
            RecoveryAction.GO_BACK_HINT -> backFailures = decision.consecutiveBackFailures
            RecoveryAction.RESTART_FROM_STEP ->
                backFailures = RecoveryPolicy.MAX_CONSECUTIVE_BACK_FAILURES
            RecoveryAction.SAFE_EXIT_HINT, RecoveryAction.SCROLL_TO_FIND -> Unit
        }
        return decision
    }

    fun reset() {
        backFailures = 0
        currentStepId = null
    }
}
