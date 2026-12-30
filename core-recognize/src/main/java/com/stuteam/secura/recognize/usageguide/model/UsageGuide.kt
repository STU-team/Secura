package com.stuteam.secura.recognize.usageguide.model

import com.stuteam.secura.recognize.RiskLevel
import com.stuteam.secura.recognize.ScreenRect

enum class UsageGuideCategory { CONTACT, SETTING, TRAVEL, MEDIA, HEALTH, SAFETY }
enum class GuideWave { P0, P1, P2 }
enum class TeachingMode { FULL, HALF, KNOWLEDGE }
enum class ActionType { TAP, LONG_PRESS, DRAG, SWIPE, TOGGLE, INPUT_SELF, VOLUME_UP }
enum class OverlayTouchMode { SHIELD_OUTSIDE_HOLE, FREE_PRACTICE }
enum class WrongActionPolicy { STAY_CURRENT_STEP }
enum class RegionHint { TOP, BOTTOM, LEFT, RIGHT, CENTER, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

data class UsageGuide(
    val id: String,
    val title: String,
    val category: UsageGuideCategory,
    val wave: GuideWave,
    val mode: TeachingMode,
    val appProfile: String,
    val targetPackage: String,
    val steps: List<UsageGuideStep>
)

data class UsageGuideStep(
    val id: String,
    val page: PageCondition,
    val targets: List<TargetSelector>,
    val action: ActionSpec?,
    val success: SuccessCondition,
    val timeoutMs: Long,
    val hintFull: String,
    val hintShort: String,
    val onWrong: WrongActionPolicy,
    val canStartHere: Boolean = true
)

data class PageCondition(
    val packages: List<String>,
    val allTexts: List<String> = emptyList(),
    val anyTexts: List<String> = emptyList(),
    val forbiddenTexts: List<String> = emptyList(),
    val anyMarkers: List<String> = emptyList(),
    val requiredTargets: List<TargetSelector> = emptyList()
)

data class TargetSelector(
    val texts: List<String> = emptyList(),
    val descs: List<String> = emptyList(),
    val resourceIds: List<String> = emptyList(),
    val classNames: List<String> = emptyList(),
    val preferClickable: Boolean = true,
    val regionHint: RegionHint? = null,
    val parentResourceIds: List<String> = emptyList(),
    val containerLabels: List<String> = emptyList()
)

data class ActionSpec(
    val type: ActionType,
    val overlayTouchMode: OverlayTouchMode,
    val holdMs: Long? = null,
    val targetProgress: Double? = null
)

sealed interface SuccessCondition {
    data class PageMatch(val page: PageCondition, val screenTimeoutMs: Long? = null) : SuccessCondition
    data class TextAppeared(val texts: List<String>) : SuccessCondition
    data class NodeState(
        val target: TargetSelector,
        val checked: Boolean?,
        val selected: Boolean?
    ) : SuccessCondition
    data class SliderReached(val target: TargetSelector, val minProgress: Double,
        val alternatives: List<TargetSelector> = emptyList()) : SuccessCondition
    data class SliderChanged(val target: TargetSelector) : SuccessCondition
    data object VolumeKeyIncreased : SuccessCondition
    data object BrightnessIncreased : SuccessCondition
    data object MediaVolumeIncreased : SuccessCondition
    data object PhotoSaved : SuccessCondition
    data object EventConfirmed : SuccessCondition
    data object StopBeforeConfirm : SuccessCondition
}

typealias ScreenPoint = com.stuteam.secura.recognize.ScreenPoint

enum class SliderGuideStatus { READY, ALREADY_AT_TARGET, UNAVAILABLE }

data class StepResolution(
    val guideId: String,
    val stepId: String,
    val pageMatched: Boolean,
    val targetFound: Boolean,
    val targetRect: ScreenRect? = null,
    val actionPoint: ScreenPoint? = null,
    val dragEndPoint: ScreenPoint? = null,
    val actionType: ActionType? = null,
    val confidence: Float = 0f,
    val unknownReason: String? = null,
    val riskLevel: RiskLevel = RiskLevel.LOW,
    val blocked: Boolean = false,
    val blockReason: String? = null,
    val haltForGuardedConfirm: Boolean = false,
    val sliderStatus: SliderGuideStatus? = null,
    val actionHint: String? = null
)
