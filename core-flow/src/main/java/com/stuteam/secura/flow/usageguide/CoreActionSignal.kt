package com.stuteam.secura.flow.usageguide

/**
 * A-20 `UserActionSignal`（app 模块）在 core-flow 层的镜像 DTO（C-16，ADR-035）。
 *
 * 依赖方向约束（ADR-029）：app → core-flow → core-recognize，core-flow 不能 import
 * `com.stuteam.secura.access.UserActionSignal`。A-21 会话编排负责把 app 信号映射成本类，
 * 再交给 [LessonStepCompletionEvaluator] 裁决。
 *
 * 脱敏约定与 A-20 一致：[label] 最多 24 字，[passwordField] 为 true 时 [label] 必须为空，
 * 洞外阻挡窗信号（[CoreSignalKind.SHIELD_OUTSIDE_TOUCH]）不携带包名与标签。
 *
 * @property holdDurationMs 按压持续时长（毫秒）。A-20 当前只下发 `TYPE_VIEW_LONG_CLICKED`
 *   事件（系统判定长按成立后才触发），没有 DOWN/UP 时长，因此本字段可空；为 null 时
 *   裁决器不做“时长明显不足”判定，只在动作类型不匹配（如长按步收到单击）时纠正。
 *   待 A 侧洞内触摸 DOWN/UP 或长按进度回调补充后，长按时长不足规则才会生效。
 * @property targetRectMatched A 侧按节点 bounds 或触摸坐标算出的目标命中结果；
 *   洞外阻挡窗产生的信号恒为 false；为 null 时裁决器用 [com.stuteam.secura.recognize.ScreenRect]
 *   与 [centerX]/[centerY] 做几何兜底判定。
 */
data class CoreActionSignal(
    val kind: CoreSignalKind,
    val packageName: String = "",
    val windowId: Int = -1,
    val simpleClassName: String = "",
    val label: String = "",
    val passwordField: Boolean = false,
    val centerX: Int = 0,
    val centerY: Int = 0,
    val eventTimeMs: Long = 0L,
    val latencyMs: Long = 0L,
    val holdDurationMs: Long? = null,
    val targetRectMatched: Boolean? = null
)

/**
 * 与 A-20 `ActionSignalKind` 一一对应的 core 层信号类型。
 */
enum class CoreSignalKind {
    CLICK,
    LONG_PRESS,
    SCROLL,
    WINDOW_CHANGED,
    CONTENT_CHANGED,
    SHIELD_OUTSIDE_TOUCH
}
