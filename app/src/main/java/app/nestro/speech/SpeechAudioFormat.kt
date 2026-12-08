package app.nestro.speech

enum class SpeechAudioFormat(val suffix: String, val mimeType: String) {
    WAV(".wav", "audio/wav"),
    MP3(".mp3", "audio/mpeg"),
    OGG(".ogg", "audio/ogg"),
    FLAC(".flac", "audio/flac"),
    M4A(".m4a", "audio/mp4")
}

object SpeechAudioFormatSniffer {

    // 只看字节，不信声明 mime
    fun sniff(bytes: ByteArray): SpeechAudioFormat? {
        if (bytes.size < 4) return null
        if (isWav(bytes)) return SpeechAudioFormat.WAV
        if (matchAscii(bytes, 0, "OggS")) return SpeechAudioFormat.OGG
        if (matchAscii(bytes, 0, "fLaC")) return SpeechAudioFormat.FLAC
        if (matchAscii(bytes, 0, "ID3")) return SpeechAudioFormat.MP3
        if (isMp3FrameSync(bytes)) return SpeechAudioFormat.MP3
        if (bytes.size >= 8 && matchAscii(bytes, 4, "ftyp")) return SpeechAudioFormat.M4A
        return null
    }

    private fun isWav(b: ByteArray): Boolean {
        if (b.size < 12) return false
        return matchAscii(b, 0, "RIFF") && matchAscii(b, 8, "WAVE")
    }

    private fun isMp3FrameSync(b: ByteArray): Boolean {
        if (b.size < 2) return false
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        return b0 == 0xFF && (b1 and 0xE0) == 0xE0
    }

    private fun matchAscii(b: ByteArray, offset: Int, s: String): Boolean {
        if (offset + s.length > b.size) return false
        for (i in s.indices) {
            if ((b[offset + i].toInt() and 0xFF) != s[i].code) return false
        }
        return true
    }
}

object SpeechHumanError {

    private val cjk = Regex("[\u4e00-\u9fff]")

    // 中文且非技术码才直出，英文永远回退
    fun message(error: Throwable?, fallback: String): String {
        val raw = error?.message?.trim()
        if (raw.isNullOrEmpty()) return fallback
        if (!cjk.containsMatchIn(raw)) return fallback
        if (raw.contains("status=")) return fallback
        if (raw.contains("Prepare failed")) return fallback
        return raw
    }
}
