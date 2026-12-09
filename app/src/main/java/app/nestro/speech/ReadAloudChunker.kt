package app.nestro.speech

import java.security.MessageDigest

/**
 * 第18轮朗读即时出声：分句切块，首块短（先合成先播，点了就响），
 * 后续块长一点预取排队连播。纯函数，JVM 单测覆盖。
 */
object ReadAloudChunker {

    const val FIRST_LIMIT = 60
    const val REST_LIMIT = 180

    private val sentenceEnd = setOf('。', '！', '？', '!', '?', '；', ';', '…')

    fun chunk(
        text: String,
        firstLimit: Int = FIRST_LIMIT,
        restLimit: Int = REST_LIMIT,
    ): List<String> {
        val normalized = text.replace(Regex("\\s+"), " ").trim()
        if (normalized.isEmpty()) return emptyList()
        val sentences = mutableListOf<String>()
        val current = StringBuilder()
        for (ch in normalized) {
            current.append(ch)
            if (ch in sentenceEnd) {
                sentences += current.toString().trim()
                current.clear()
            }
        }
        if (current.isNotBlank()) sentences += current.toString().trim()

        val chunks = mutableListOf<String>()
        var limit = firstLimit
        val block = StringBuilder()
        fun flush() {
            if (block.isNotBlank()) chunks += block.toString().trim()
            block.clear()
            limit = restLimit
        }
        for (sentence in sentences) {
            var rest = sentence
            while (rest.isNotEmpty()) {
                val room = limit - block.length - if (block.isEmpty()) 0 else 1
                when {
                    rest.length <= room -> {
                        if (block.isNotEmpty()) block.append(' ')
                        block.append(rest)
                        rest = ""
                    }
                    block.isNotEmpty() -> flush()
                    else -> {
                        // 单句超上限：硬切，不丢字。
                        chunks += rest.take(limit)
                        rest = rest.drop(limit).trimStart()
                        limit = restLimit
                    }
                }
            }
        }
        flush()
        return chunks.filter { it.isNotBlank() }
    }

    /** 缓存键含预置+音色+文本：换音色绝不播旧缓存（设置音色=播放音色）。 */
    fun cacheKey(presetId: String, voice: String?, text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$presetId|${voice.orEmpty()}|$text".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
