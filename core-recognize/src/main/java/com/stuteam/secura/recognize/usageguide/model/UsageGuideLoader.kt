package com.stuteam.secura.recognize.usageguide.model

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.IOException
import java.io.StringReader

sealed interface GuideLoadResult<out T> {
    data class Loaded<T>(val value: T) : GuideLoadResult<T>
    data class Invalid(val source: String, val reason: String) : GuideLoadResult<Nothing>
}

object UsageGuideLoader {
    private val jsonAdapter = Gson().getAdapter(JsonElement::class.java)

    fun load(source: String, json: String): GuideLoadResult<UsageGuide> = try {
        val root = JsonReader(StringReader(json)).use { reader ->
            val value = jsonAdapter.read(reader).objectValue("引导")
            if (reader.peek() != JsonToken.END_DOCUMENT) throw JsonParseException("Trailing JSON data")
            value
        }
        val id = root.id("id")
        require(source.substringAfterLast('/').substringAfterLast('\\') == "$id.json") {
            "文件名必须为 $id.json"
        }
        val category = root.enum<UsageGuideCategory>("category")
        val folder = source.replace('\\', '/').substringBeforeLast('/', "").substringAfterLast('/')
        if (folder.isNotEmpty()) {
            require(folder == category.name.lowercase()) { "文件目录与 category 不一致" }
        }
        val mode = root.enum<TeachingMode>("mode")
        val steps = root.array("steps").mapIndexed { index, element ->
            try {
                step(element.objectValue("步骤"), mode)
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("steps[$index]: ${e.message}", e)
            }
        }
        require(steps.isNotEmpty()) { "steps 至少包含一步" }
        require(steps.map { it.id }.toSet().size == steps.size) { "步骤 ID 重复" }
        if (mode == TeachingMode.HALF) {
            require(steps.last().success == SuccessCondition.StopBeforeConfirm) {
                "HALF 引导必须以 STOP_BEFORE_CONFIRM 结束"
            }
        }
        require(steps.dropLast(1).none { it.success == SuccessCondition.StopBeforeConfirm }) {
            "STOP_BEFORE_CONFIRM 只能出现在最后一步"
        }
        GuideLoadResult.Loaded(
            UsageGuide(
                id, root.string("title"), category, root.enum("wave"), mode,
                root.id("appProfile"), root.string("targetPackage"), steps
            )
        )
    } catch (e: JsonParseException) {
        GuideLoadResult.Invalid(source, "JSON 格式错误")
    } catch (e: IOException) {
        GuideLoadResult.Invalid(source, "JSON 格式错误")
    } catch (e: IllegalArgumentException) {
        GuideLoadResult.Invalid(source, e.message ?: "引导配置无效")
    }

    /** 调用方一次传入完整目录，跨分类检查全局 ID。 */
    fun loadCatalog(sources: Map<String, String>): GuideLoadResult<List<UsageGuide>> {
        val guides = linkedMapOf<String, UsageGuide>()
        for ((source, json) in sources) {
            // A 的入口目录只描述卡片，不包含练习步骤。
            val path = source.replace('\\', '/')
            if (path == "catalog.json" || path.endsWith("/guides/catalog.json") || path == "guides/catalog.json") continue
            when (val result = load(source, json)) {
                is GuideLoadResult.Invalid -> return result
                is GuideLoadResult.Loaded -> {
                    val guide = result.value
                    if (guides.putIfAbsent(guide.id, guide) != null) {
                        return GuideLoadResult.Invalid(source, "引导 ID 重复：${guide.id}")
                    }
                }
            }
        }
        return GuideLoadResult.Loaded(guides.values.toList())
    }

    private fun step(json: JsonObject, mode: TeachingMode): UsageGuideStep {
        val page = page(json.required("page").objectValue("page"))
        val targets = json.present("target")?.let { target ->
            if (target.isJsonArray) target.asJsonArray.map { selector(it.objectValue("target")) }
            else listOf(selector(target.objectValue("target")))
        }.orEmpty()
        val action = json.present("action")?.objectValue("action")?.let(::action)
        val success = success(json.required("success").objectValue("success"))
        val full = json.string("hintFull")
        val short = json.string("hintShort")
        val timeout = json.optionalLong("timeoutMs") ?: throw IllegalArgumentException("缺少 timeoutMs")
        require(timeout > 0) { "timeoutMs 必须大于 0" }
        require(full.codePointCount(0, full.length) <= 24 && short.codePointCount(0, short.length) <= 14) {
            "hintFull 最多 24 字，hintShort 最多 14 字"
        }
        if (success == SuccessCondition.StopBeforeConfirm) {
            require(action == null && targets.isEmpty()) { "安全截断步骤不能配置动作或高亮目标" }
        } else if (action?.type == ActionType.VOLUME_UP) {
            require(targets.isEmpty() && action.overlayTouchMode == OverlayTouchMode.FREE_PRACTICE &&
                success == SuccessCondition.VolumeKeyIncreased) { "音量键只检查媒体音量变化" }
        } else if (action?.type == ActionType.INPUT_SELF) {
            require(targets.isEmpty() && action.overlayTouchMode == OverlayTouchMode.FREE_PRACTICE &&
                success is SuccessCondition.PageMatch
            ) { "自主选择不能指定输入框或代操作，须用返回页面核验" }
        } else if (mode != TeachingMode.KNOWLEDGE) {
            require(action != null) { "真实 App 练习步骤必须配置 action" }
            require(targets.isNotEmpty() || action.type == ActionType.SWIPE) { "该动作必须配置 target" }
        }
        if (success is SuccessCondition.PageMatch && success.screenTimeoutMs != null) {
            require(action?.type == ActionType.TAP && targets.singleOrNull()?.texts?.size == 1) {
                "息屏选择需要明确的时长选项"
            }
        }
        if (success == SuccessCondition.PhotoSaved) {
            require(action?.type == ActionType.TAP && targets.isNotEmpty()) {
                "拍照步骤需要明确的快门点击目标"
            }
        }
        if (success == SuccessCondition.BrightnessIncreased || success == SuccessCondition.MediaVolumeIncreased) {
            require(action?.type == ActionType.DRAG && action.targetProgress == null && targets.isNotEmpty()) {
                "亮度和媒体音量练习需要有明确目标的相对拖动"
            }
        }
        require(success != SuccessCondition.VolumeKeyIncreased || action?.type == ActionType.VOLUME_UP)
        if (success is SuccessCondition.SliderChanged) {
            require(action?.type == ActionType.DRAG && targets.singleOrNull() == success.target)
        }
        if (success is SuccessCondition.SliderReached) {
            require(action?.type == ActionType.DRAG && (action.targetProgress ?: -1.0) >= success.minProgress) {
                "滑块示范进度不得低于验收进度"
            }
        }
        if (mode != TeachingMode.KNOWLEDGE) {
            val labels = targets.flatMap { it.texts + it.descs + it.resourceIds }.map { it.filterNot(Char::isWhitespace) }
            require(labels.none { sensitiveTarget.containsMatchIn(it) }) {
                "目标包含密码、验证码或支付确认"
            }
            require(listOf(full, short).none { sensitiveInstruction.containsMatchIn(it.filterNot(Char::isWhitespace)) }) {
                "提示包含密码、验证码或支付操作"
            }
        }
        return UsageGuideStep(
            json.id("id"), page, targets, action, success, timeout, full, short, json.enum("onWrong"),
            json.boolean("canStartHere") ?: true
        )
    }

    private fun page(json: JsonObject): PageCondition {
        val packages = json.strings("packages")
        require(packages.isNotEmpty()) { "page.packages 不能为空" }
        return PageCondition(
            packages, json.strings("allTexts"), json.strings("anyTexts"), json.strings("forbiddenTexts"),
            json.strings("anyMarkers"),
            json.present("requiredTargets")?.let {
                json.array("requiredTargets").map { item -> selector(item.objectValue("requiredTargets")) }
            }.orEmpty()
        )
    }

    private fun selector(json: JsonObject): TargetSelector {
        val selector = TargetSelector(
            json.strings("texts"), json.strings("descs"), json.strings("resourceIds"),
            json.strings("classNames"), json.boolean("preferClickable") ?: true,
            json.present("regionHint")?.let { json.enum<RegionHint>("regionHint") },
            json.strings("parentResourceIds"), json.strings("containerLabels")
        )
        require((selector.texts + selector.descs + selector.resourceIds + selector.classNames).isNotEmpty()) {
            "target 必须提供文字、描述、资源 ID 或控件类型"
        }
        return selector
    }

    private fun action(json: JsonObject): ActionSpec {
        val type = json.enum<ActionType>("type")
        val hold = json.optionalLong("holdMs")
        require(hold == null || (hold > 0 && type == ActionType.LONG_PRESS)) {
            "holdMs 仅用于长按且必须大于 0"
        }
        val progress = json.progress("targetProgress")
        require(progress == null || type == ActionType.DRAG) { "targetProgress 仅用于拖动" }
        return ActionSpec(type, json.enum("overlayTouchMode"), hold, progress)
    }

    private fun success(json: JsonObject): SuccessCondition = when (val type = json.string("type")) {
        "PAGE_MATCH" -> SuccessCondition.PageMatch(
            page(json.required("page").objectValue("success.page")),
            json.optionalLong("screenTimeoutMs")?.also { require(it > 0) { "息屏时长必须为正数" } }
        )
        "TEXT_APPEARED" -> SuccessCondition.TextAppeared(json.strings("texts").also {
            require(it.isNotEmpty()) { "TEXT_APPEARED 必须配置 texts" }
        })
        "NODE_STATE" -> {
            val checked = json.boolean("checked")
            val selected = json.boolean("selected")
            require(checked != null || selected != null) { "NODE_STATE 必须配置 checked 或 selected" }
            SuccessCondition.NodeState(selector(json.required("target").objectValue("success.target")), checked, selected)
        }
        "SLIDER_REACHED" -> SuccessCondition.SliderReached(
            selector(json.required("target").objectValue("success.target")),
            json.progress("minProgress") ?: throw IllegalArgumentException("缺少 minProgress"),
            json.present("alternatives")?.let {
                json.array("alternatives").map { item -> selector(item.objectValue("alternatives")) }
            }.orEmpty()
        )
        "SLIDER_CHANGED" -> SuccessCondition.SliderChanged(selector(json.required("target").objectValue("success.target")))
        "VOLUME_KEY_INCREASED" -> SuccessCondition.VolumeKeyIncreased
        "PHOTO_SAVED" -> SuccessCondition.PhotoSaved
        "MEDIA_VOLUME_INCREASED" -> SuccessCondition.MediaVolumeIncreased
        "BRIGHTNESS_INCREASED" -> SuccessCondition.BrightnessIncreased
        "EVENT_CONFIRMED" -> SuccessCondition.EventConfirmed
        "STOP_BEFORE_CONFIRM" -> SuccessCondition.StopBeforeConfirm
        else -> throw IllegalArgumentException("未知 success.type：$type")
    }

    private val idPattern = Regex("[a-z][a-z0-9_]*")
    private val sensitiveTarget = Regex(
        "密码|驗證碼|验证码|确认付款|确认支付|确认转账|立即支付|立即付款|支付确认|付款确认|支付|付款|转账|password|passcode|verify_code|verification_code|otp|pay_now|confirm_pay|confirm_transfer",
        RegexOption.IGNORE_CASE
    )
    private val sensitiveInstruction = Regex(
        "(?:输入|填写|填入).{0,8}(?:密码|验证码)|(?:点(?:击|一下)?|按下|选择)\\s*(?:立即|确认|继续)?(?:付款|支付|转账)|确认(?:付款|支付|转账)"
    )

    private fun JsonObject.present(name: String) = get(name)?.takeUnless { it.isJsonNull }
    private fun JsonObject.required(name: String) =
        present(name) ?: throw IllegalArgumentException("缺少 $name")

    private fun JsonElement.objectValue(name: String): JsonObject {
        require(isJsonObject) { "$name 必须是对象" }
        return asJsonObject
    }

    private fun JsonElement.stringValue(name: String): String {
        require(isJsonPrimitive && asJsonPrimitive.isString && asString.isNotBlank()) { "$name 必须是非空字符串" }
        return asString
    }

    private fun JsonObject.string(name: String) = required(name).stringValue(name)
    private fun JsonObject.id(name: String) = string(name).also {
        require(idPattern.matches(it)) { "$name 必须使用小写字母、数字或下划线，并以字母开头" }
    }

    private inline fun <reified T : Enum<T>> JsonObject.enum(name: String): T {
        val value = string(name)
        return enumValues<T>().firstOrNull { it.name.equals(value, ignoreCase = true) }
            ?: throw IllegalArgumentException("$name 不支持 $value")
    }

    private fun JsonObject.array(name: String) = required(name).let {
        require(it.isJsonArray) { "$name 必须是数组" }
        it.asJsonArray
    }

    private fun JsonObject.strings(name: String): List<String> =
        if (present(name) == null) emptyList() else array(name).map { it.stringValue(name) }

    private fun JsonObject.boolean(name: String) = present(name)?.let {
        require(it.isJsonPrimitive && it.asJsonPrimitive.isBoolean) { "$name 必须是布尔值" }
        it.asBoolean
    }

    private fun JsonObject.optionalLong(name: String): Long? = present(name)?.let {
        require(it.isJsonPrimitive && it.asJsonPrimitive.isNumber) { "$name 必须是整数" }
        it.asString.toLongOrNull() ?: throw IllegalArgumentException("$name 必须是整数")
    }

    private fun JsonObject.progress(name: String): Double? = present(name)?.let {
        require(it.isJsonPrimitive && it.asJsonPrimitive.isNumber) { "$name 必须是数值" }
        it.asDouble.also { value -> require(value in 0.0..1.0) { "$name 必须在 0 到 1 之间" } }
    }
}
