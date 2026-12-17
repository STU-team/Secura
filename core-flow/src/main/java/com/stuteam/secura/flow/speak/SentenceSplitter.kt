package com.stuteam.secura.flow.speak

/**
 * 长句断句工具。
 *
 * 原则：一步一句、长辈听着不喘不过气。优先按中文标点切；
 * 没有标点的长句再按字数兜底，避免一整句塞进 TTS 被吞字。
 */
object SentenceSplitter {

    /** 单句最长字数，超过则在中间找停顿点兜底切分 */
    private const val MAX_CHARS = 20

    /** 可作为切分点的句末/句中标点 */
    private val SPLIT_PUNCTUATION = charArrayOf(
        '。', '！', '？', '；', '，', '、', '：', '?', ';', ','
    )

    /**
     * 把一段播报文本切成可依次朗读的短句。
     * 空串、空白串返回空列表；去除每句首尾空白，保留原句标点语气。
     */
    fun split(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()

        // 先按标点拆，切分点保留在句尾
        val byPunctuation = mutableListOf<String>()
        val current = StringBuilder()
        for (ch in text.trim()) {
            current.append(ch)
            if (ch in SPLIT_PUNCTUATION) {
                byPunctuation.add(current.toString())
                current.clear()
            }
        }
        if (current.isNotEmpty()) byPunctuation.add(current.toString())

        // 再对仍过长的片段按字数兜底切
        val result = mutableListOf<String>()
        for (segment in byPunctuation) {
            val trimmed = segment.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.length <= MAX_CHARS) {
                result.add(trimmed)
            } else {
                chunkByLength(trimmed, result)
            }
        }
        return result
    }

    /** 无标点的超长片段，按 [MAX_CHARS] 硬切，最后一段不足也算一句 */
    private fun chunkByLength(text: String, sink: MutableList<String>) {
        var start = 0
        while (start < text.length) {
            val end = minOf(start + MAX_CHARS, text.length)
            sink.add(text.substring(start, end).trim())
            start = end
        }
    }
}
