package app.nestro.speech

import app.nestro.data.VoiceMessageMarker
import app.nestro.data.VoiceMessageState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 第十一轮第 3 项：语音直发编排——气泡先行、转写后台回填。
 * 调用方在松手时先把 pending 气泡放进消息列表（当帧出现，不等转写），
 * 本协调器只负责后台转写：成功原地回填 done + 触发回复；失败原地置 failed
 * （气泡保留、音频已落盘可重试），绝不丢消息、绝不吞错误。
 *
 * transcribe 抛 [VoiceTranscriptionUnavailable] 表示还没配置语音识别，
 * 气泡文案据此引导去配置；其余异常一律 failed/error。
 */
class VoiceTranscriptionUnavailable(message: String) : IllegalStateException(message)

class VoiceDirectSendCoordinator(
    private val scope: CoroutineScope,
    private val transcribe: suspend (wav: ByteArray) -> String,
    private val onMessageUpdated: (messageId: String, content: String) -> Unit,
    private val onTranscriptReady: (messageId: String, transcript: String) -> Unit
) {
    fun transcribeInBackground(
        messageId: String,
        durationMs: Long,
        audioFileName: String?,
        wav: ByteArray
    ) {
        scope.launch {
            try {
                val text = transcribe(wav).trim()
                if (text.isBlank()) {
                    onMessageUpdated(
                        messageId,
                        VoiceMessageMarker.encode(
                            durationMs, VoiceMessageState.FAILED, audioFileName, "", "error"
                        )
                    )
                } else {
                    onMessageUpdated(
                        messageId,
                        VoiceMessageMarker.encode(
                            durationMs, VoiceMessageState.DONE, audioFileName, text
                        )
                    )
                    onTranscriptReady(messageId, text)
                }
            } catch (error: VoiceTranscriptionUnavailable) {
                onMessageUpdated(
                    messageId,
                    VoiceMessageMarker.encode(
                        durationMs, VoiceMessageState.FAILED, audioFileName, "", "no-asr"
                    )
                )
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                onMessageUpdated(
                    messageId,
                    VoiceMessageMarker.encode(
                        durationMs, VoiceMessageState.FAILED, audioFileName, "", "error"
                    )
                )
            }
        }
    }
}
