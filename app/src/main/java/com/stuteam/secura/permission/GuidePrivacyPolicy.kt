package com.stuteam.secura.permission

/**
 * A-24 权限收口与系统窗口采集规则（纯 Kotlin，不引用 Android 类，便于 JVM 断言）。
 * 权限字符串使用字面量，避免纯 JVM 测试加载 android.Manifest。
 */
enum class GuidePermissionFeature { GUIDE_BASE, VOICE_WAKE, FRONT_FACE_RECHECK }

object GuidePrivacyPolicy {
    /** 非引导必要的前摄复核默认关闭；当前引导流程不启用 FaceGate。 */
    const val FRONT_FACE_RECHECK_DEFAULT_ENABLED: Boolean = false

    const val RECORD_AUDIO_PERMISSION: String = "android.permission.RECORD_AUDIO"
    const val SYSTEMUI_PACKAGE: String = "com.android.systemui"

    /** 引导本体（无障碍 + 悬浮窗均为系统设置项，不走运行时权限弹窗）与语音唤醒所需运行时权限。 */
    fun requiredRuntimePermissions(feature: GuidePermissionFeature): List<String> = when (feature) {
        GuidePermissionFeature.GUIDE_BASE -> emptyList()
        GuidePermissionFeature.VOICE_WAKE -> listOf(RECORD_AUDIO_PERMISSION)
        GuidePermissionFeature.FRONT_FACE_RECHECK ->
            if (FRONT_FACE_RECHECK_DEFAULT_ENABLED) listOf("android.permission.CAMERA") else emptyList()
    }

    val PERMISSION_DIALOG_PACKAGES: Set<String> = setOf(
        "com.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.permissioncontroller",
        "com.coloros.securitypermission",
        "com.oplus.securitypermission",
        "com.coloros.safecenter",
        "com.oplus.safecenter",
        "com.coloros.safecenter.permission",
        "com.oplus.packageinstaller",
        "com.coloros.packageinstaller"
    )

    /**
     * 系统窗口采集规则：仅采集目标应用普通页面；本应用、权限弹窗、桌面状态栏/通知栏窗口和锁屏期间一律不采集。
     */
    fun shouldCollectWindow(
        packageName: String,
        ownPackage: String,
        targetPackages: Set<String>,
        screenLocked: Boolean
    ): Boolean {
        if (screenLocked || packageName.isBlank() || packageName == ownPackage) return false
        if (packageName == SYSTEMUI_PACKAGE || packageName in PERMISSION_DIALOG_PACKAGES) return false
        return packageName in targetPackages
    }

    private val SENSITIVE_KEYWORDS = listOf(
        "验证码", "密码", "身份证", "证件号", "口令", "验证码输入",
        "password", "captcha", "otp"
    )

    /** 密码、验证码、身份证等敏感输入框识别（结合系统 isPassword 与提示/资源名关键字）。 */
    fun isSensitiveInput(
        isPassword: Boolean,
        isEditable: Boolean,
        className: String,
        viewIdResourceName: String,
        hintText: String
    ): Boolean {
        if (isPassword) return true
        if (!isEditable) return false
        val hay = "$className $viewIdResourceName $hintText".lowercase()
        return SENSITIVE_KEYWORDS.any { it in hay }
    }

    /**
     * 输入框文本收口：密码与敏感输入框连提示和描述也不取；普通可编辑框只取占位提示，绝不取已输入的 text。
     * 返回 Pair(可采集text, 可采集desc)。
     */
    fun sanitizeInputText(
        isPassword: Boolean,
        isEditable: Boolean,
        text: String?,
        hintText: String?,
        contentDescription: String?
    ): Pair<String, String> {
        if (!isEditable && !isPassword) return (text.orEmpty()) to (contentDescription.orEmpty())
        if (isPassword) return "" to ""
        val sensitive = isSensitiveInput(false, true, "", "", hintText.orEmpty())
        return "" to (if (sensitive) "" else hintText.orEmpty())
    }
}
