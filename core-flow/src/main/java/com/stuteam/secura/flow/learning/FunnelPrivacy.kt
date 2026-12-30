package com.stuteam.secura.flow.learning

/**
 * C-23 本机学习数据隐私工具（纯 Kotlin，可单测）。
 *
 * 两条红线：
 * 1. 漏斗记录只允许出现引导/步骤 ID 与数值统计；任何自由文本（页面文字、聊天、
 *    截图路径、联系人姓名电话）都不得进入存储，ID 类字段走 [sanitizeId] 白名单；
 * 2. 日志/排查文件若被误传入敏感文本，统一用 [redact] 掩码后再落盘或打印。
 *
 * 注意：[redact] 是“兜底掩码”，不能替代“不采集”；漏斗模型本身没有任何文本字段。
 */
object FunnelPrivacy {

    /** 引导/步骤 ID 允许的字符：小写字母、数字、下划线、连字符，长度 1..64。 */
    private val SAFE_ID = Regex("[a-z0-9_-]{1,64}")

    /** 不合规 ID（含中文、空格、手机号、超长串等）统一归为 unknown，绝不原样存储。 */
    fun sanitizeId(raw: String?): String {
        val v = raw?.trim()?.lowercase().orEmpty()
        if (!SAFE_ID.matches(v)) return "unknown"
        // 纯数字且呈手机号/证件号/银行卡形态，视为误把敏感号码当 ID，拒绝落库。
        if (PHONE.matches(v) || ID_CARD.matches(v) || BANK_CARD.matches(v)) return "unknown"
        return v
    }

    // 带分隔符的手机号（138 0013 8000 / 138-0013-8000）先于普通手机号匹配。
    // 1[3-9]\d 已吃掉前 3 位，后面再补 8 位，共 11 位。
    private val PHONE_SEPARATED = Regex("(?<!\\d)1[3-9]\\d(?:[\\s-]?\\d){8}(?!\\d)")
    private val PHONE = Regex("(?<!\\d)1[3-9]\\d{9}(?!\\d)")
    private val ID_CARD = Regex("(?<!\\d)\\d{17}[0-9Xx](?!\\d)")
    private val BANK_CARD = Regex("(?<!\\d)\\d{16,19}(?!\\d)")

    private val VERIFY_CODE = Regex(
        "(验证码|校验码|动态码|短信码|code)([^0-9]{0,6})(\\d{4,8})",
        RegexOption.IGNORE_CASE
    )
    private val PASSWORD = Regex(
        "(密码|口令|password|passwd|pwd)([^\\s]{0,4}[：:=]?\\s*)(\\S+)",
        RegexOption.IGNORE_CASE
    )

    /** 把常见敏感片段替换为掩码；非敏感文本原样返回。 */
    fun redact(text: String?): String {
        if (text.isNullOrEmpty()) return text.orEmpty()
        var out = text
        out = PHONE_SEPARATED.replace(out) { "1**********" }
        // 身份证 18 位先于银行卡 16..19 位匹配，避免被银行卡规则提前吞掉。
        out = ID_CARD.replace(out) { "******************" }
        out = BANK_CARD.replace(out) { "****************" }
        out = PHONE.replace(out) { "1**********" }
        out = VERIFY_CODE.replace(out) { m ->
            m.groupValues[1] + m.groupValues[2] + "******"
        }
        out = PASSWORD.replace(out) { m ->
            m.groupValues[1] + m.groupValues[2] + "******"
        }
        return out
    }
}
