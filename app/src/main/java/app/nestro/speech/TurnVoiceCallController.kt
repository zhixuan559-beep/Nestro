package app.nestro.speech

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max

/**
 * 跟随全局语音配置（ASR + 对话模型 + TTS/音色）的轮次语音通话控制器。
 * 采集 16 kHz 单声道 PCM16（与 SpeechWavCodec 及 DeepSeek/百炼/Groq/OpenAI ASR 一致），
 * 通过能量 VAD 切分说话片段后依次执行：ASR 转写 -> 对话模型回复 -> TTS 合成并播放（带所选音色）。
 */
class TurnVoiceCallController(
    private val context: Context,
    private val asrConfig: SpeechProviderConfig,
    private val ttsConfig: SpeechProviderConfig,
    private val inputProvider: SpeechInputProvider,
    private val outputProvider: SpeechOutputProvider,
    private val onReplyTurn: suspend (userTranscript: String, history: List<Pair<String, String>>) -> String,
    private val onTranscript: (text: String, isFinal: Boolean) -> Unit,
    private val onError: (String) -> Unit
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val running = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val turnBusy = AtomicBoolean(false)
    @Volatile private var microphoneMuted = false
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var captureThread: Thread? = null
    @Volatile private var activePlayer: MediaPlayer? = null
    @Volatile private var activeTempAudio: File? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val historyLock = Any()
    private val history = mutableListOf<Pair<String, String>>()

    @Volatile var onAudioLevels: ((micLevel: Float, speakerLevel: Float) -> Unit)? = null
    @Volatile private var lastLevelReportAt = 0L

    fun setMicrophoneMuted(muted: Boolean) {
        microphoneMuted = muted
        if (muted) {
            onAudioLevels?.invoke(0f, 0f)
        }
    }

    fun start() {
        check(!closed.get()) { "语音通话控制器已关闭" }
        check(appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            "尚未获得麦克风权限"
        }
        check(running.compareAndSet(false, true)) { "语音通话已经启动" }
        val minInput = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minInput <= 0) {
            running.set(false)
            error("当前设备不支持 16 kHz PCM 录音")
        }
        val input = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                max(minInput * 2, FRAME_BYTES * 4)
            )
        } catch (error: Throwable) {
            running.set(false)
            throw error
        }
        if (input.state != AudioRecord.STATE_INITIALIZED) {
            input.release()
            running.set(false)
            error("无法初始化麦克风录音")
        }
        recorder = input
        try {
            input.startRecording()
        } catch (error: Throwable) {
            close()
            throw IllegalStateException("无法启动语音通话录音：${error.message ?: "设备错误"}", error)
        }

        captureThread = Thread({
            val frame = ByteArray(FRAME_BYTES)
            val preRoll = ArrayDeque<ByteArray>(PRE_ROLL_FRAMES)
            val utterance = ByteArrayOutputStream()
            var capturingSpeech = false
            var silenceMs = 0L
            var speechMs = 0L

            fun resetCapture() {
                capturingSpeech = false
                silenceMs = 0L
                speechMs = 0L
                utterance.reset()
                preRoll.clear()
            }

            try {
                while (running.get()) {
                    val count = input.read(frame, 0, frame.size, AudioRecord.READ_BLOCKING)
                    if (count <= 0) {
                        if (running.get() && (count == AudioRecord.ERROR_INVALID_OPERATION ||
                                count == AudioRecord.ERROR_BAD_VALUE ||
                                count == AudioRecord.ERROR_DEAD_OBJECT)
                        ) {
                            throw IllegalStateException("麦克风录音设备已失效（$count）")
                        }
                        continue
                    }
                    if (microphoneMuted || turnBusy.get()) {
                        if (capturingSpeech) resetCapture()
                        reportMicLevel(0f)
                        continue
                    }
                    val rms = RealtimeVoiceAudioController.pcm16RmsLevel(frame, count)
                    reportMicLevel(rms)
                    val chunk = frame.copyOf(count)
                    val frameMs = (count / BYTES_PER_MS).toLong().coerceAtLeast(1L)

                    if (!capturingSpeech) {
                        if (rms >= RealtimeVoiceAudioController.SPEAKING_LEVEL_THRESHOLD) {
                            capturingSpeech = true
                            silenceMs = 0L
                            speechMs = frameMs
                            preRoll.forEach { utterance.write(it) }
                            preRoll.clear()
                            utterance.write(chunk)
                        } else {
                            if (preRoll.size >= PRE_ROLL_FRAMES) preRoll.removeFirst()
                            preRoll.addLast(chunk)
                        }
                    } else {
                        if (utterance.size() + chunk.size <= MAX_UTTERANCE_BYTES) {
                            utterance.write(chunk)
                        }
                        if (rms >= RealtimeVoiceAudioController.SPEAKING_LEVEL_THRESHOLD) {
                            speechMs += frameMs
                            silenceMs = 0L
                        } else {
                            silenceMs += frameMs
                        }
                        val reachedEnd = silenceMs >= SILENCE_HANGOVER_MS || utterance.size() >= MAX_UTTERANCE_BYTES
                        if (reachedEnd) {
                            val pcmBytes = utterance.toByteArray()
                            val capturedSpeechMs = speechMs
                            resetCapture()
                            if (capturedSpeechMs >= MIN_SPEECH_MS && pcmBytes.size >= 2 && pcmBytes.size % 2 == 0) {
                                dispatchTurn(SpeechWavCodec.encode(pcmBytes))
                            }
                        }
                    }
                }
            } catch (error: Throwable) {
                if (running.get()) {
                    onError(error.message ?: "语音通话采集失败")
                }
                running.set(false)
            }
        }, "NestroTurnCallMic").apply {
            isDaemon = true
            start()
        }
    }

    private fun dispatchTurn(wav: ByteArray) {
        if (!turnBusy.compareAndSet(false, true)) return
        scope.launch {
            try {
                val transcriptText = inputProvider.transcribe(wav, "audio/wav", asrConfig).text.trim()
                if (transcriptText.isBlank()) return@launch
                onTranscript(transcriptText, true)
                val turnSnapshot = synchronized(historyLock) {
                    history.add("user" to transcriptText)
                    if (history.size > MAX_HISTORY_MESSAGES) {
                        history.removeAt(0)
                    }
                    history.toList()
                }
                val reply = onReplyTurn(transcriptText, turnSnapshot).trim()
                if (reply.isBlank()) return@launch
                synchronized(historyLock) {
                    history.add("assistant" to reply)
                    if (history.size > MAX_HISTORY_MESSAGES) {
                        history.removeAt(0)
                    }
                }
                // 第18轮：回话分句合成播放，首句先出声，不等整段合成完
                // （旧版整段 synthesize 慢/失败就整通没回话）。
                for (chunk in ReadAloudChunker.chunk(reply)) {
                    if (!running.get() || closed.get()) break
                    val audio = outputProvider.synthesize(chunk, ttsConfig)
                    if (running.get() && !closed.get()) {
                        playSynthesizedAudio(audio)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val msg = error.message.orEmpty()
                // 空录音或环境杂音触发的空识别不中断整通电话，继续监听下一句
                if (msg.contains("未返回识别文本") || msg.contains("没有录到语音")) {
                    return@launch
                }
                if (running.get() && !closed.get()) {
                    onError(msg.ifBlank { "语音通话处理失败" })
                }
            } finally {
                onAudioLevels?.invoke(0f, 0f)
                turnBusy.set(false)
            }
        }
    }

    private suspend fun playSynthesizedAudio(audio: SpeechAudio) {
        val suffix = when (audio.mimeType.lowercase().substringBefore(';').trim()) {
            "audio/wav", "audio/x-wav" -> ".wav"
            "audio/ogg" -> ".ogg"
            else -> ".mp3"
        }
        val tempFile = File.createTempFile("nestro-call-", suffix, appContext.cacheDir)
        activeTempAudio = tempFile
        tempFile.writeBytes(audio.bytes)
        try {
            onAudioLevels?.invoke(0f, 0.25f)
            suspendCancellableCoroutine<Unit> { continuation ->
                val player = MediaPlayer()
                activePlayer = player
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                player.setOnPreparedListener {
                    if (!running.get() || closed.get()) {
                        runCatching { it.release() }
                        if (activePlayer === it) activePlayer = null
                        if (continuation.isActive) continuation.resume(Unit)
                    } else {
                        it.start()
                    }
                }
                player.setOnCompletionListener {
                    runCatching { it.release() }
                    if (activePlayer === it) activePlayer = null
                    if (continuation.isActive) continuation.resume(Unit)
                }
                player.setOnErrorListener { mp, _, _ ->
                    runCatching { mp.release() }
                    if (activePlayer === mp) activePlayer = null
                    if (continuation.isActive) {
                        continuation.resumeWithException(IllegalStateException("通话语音播放失败"))
                    }
                    true
                }
                continuation.invokeOnCancellation {
                    runCatching { player.stop() }
                    runCatching { player.release() }
                    if (activePlayer === player) activePlayer = null
                }
                player.setDataSource(tempFile.absolutePath)
                player.prepareAsync()
            }
        } finally {
            activePlayer?.let {
                runCatching { it.release() }
                activePlayer = null
            }
            activeTempAudio = null
            tempFile.delete()
            onAudioLevels?.invoke(0f, 0f)
        }
    }

    private fun reportMicLevel(micLevel: Float) {
        val now = System.currentTimeMillis()
        if (now - lastLevelReportAt < 120L) return
        lastLevelReportAt = now
        onAudioLevels?.invoke(micLevel, 0f)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        running.set(false)
        scope.cancel()
        runCatching { recorder?.stop() }
        if (Thread.currentThread() !== captureThread) {
            runCatching { captureThread?.join(1_000) }
        }
        runCatching { recorder?.release() }
        recorder = null
        captureThread = null
        activePlayer?.let { player ->
            runCatching { player.stop() }
            runCatching { player.release() }
        }
        activePlayer = null
        activeTempAudio?.delete()
        activeTempAudio = null
    }

    private companion object {
        const val SAMPLE_RATE = SpeechRecordingController.SAMPLE_RATE
        const val BYTES_PER_MS = SAMPLE_RATE * 2 / 1000
        const val FRAME_BYTES = 2560 // 80 ms @ 16 kHz mono PCM16
        const val PRE_ROLL_FRAMES = 4
        const val MIN_SPEECH_MS = 240L
        const val SILENCE_HANGOVER_MS = 1_000L
        const val MAX_UTTERANCE_BYTES = SAMPLE_RATE * 2 * 25
        const val MAX_HISTORY_MESSAGES = 12
    }
}
