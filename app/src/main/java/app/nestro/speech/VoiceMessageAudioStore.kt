package app.nestro.speech

import android.content.Context
import java.io.File

/**
 * 第十一轮第 3 项：语音消息真录音落盘 filesDir/voice-messages/<messageId>.wav，
 * 气泡点按用 MediaPlayer 播真录音，转写失败重试读回同一份 WAV。
 * 文件名只认 messageId 派生的安全名，不接受路径。
 */
class VoiceMessageAudioStore(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "voice-messages")

    fun save(messageId: String, wav: ByteArray): String {
        val fileName = fileNameFor(messageId)
        dir.mkdirs()
        File(dir, fileName).writeBytes(wav)
        return fileName
    }

    fun read(fileName: String): ByteArray? =
        file(fileName)?.takeIf { it.isFile }?.readBytes()

    fun file(fileName: String): File? =
        fileName.takeIf { SAFE_NAME.matches(it) }?.let { File(dir, it) }

    fun delete(fileName: String) {
        file(fileName)?.delete()
    }

    companion object {
        private val SAFE_NAME = Regex("[A-Za-z0-9._-]{1,120}\\.wav")

        fun fileNameFor(messageId: String): String {
            val safe = messageId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
            require(safe.isNotBlank()) { "语音消息标识无效" }
            return "$safe.wav"
        }
    }
}
