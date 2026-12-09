package app.nestro.speech

import android.content.Context
import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * 第18轮朗读播放器：点了即时出声。
 * - 分句切块，首块短先合成先播，后续块在播放时预取排队连播；
 * - 音频按（预置+音色+文本）缓存，复播零等待，换音色不播旧缓存；
 * - 云端已配时失败只说人话，绝不静默换本机声（旧版回退本机 TTS，
 *   听到的就不是设置音色）；没配云端才由调用方走本机朗读。
 */
class ReadAloudPlayer(
    context: Context,
    private val scope: CoroutineScope,
    private val onStatus: (String) -> Unit,
) {
    private val appContext = context.applicationContext
    private var job: Job? = null
    @Volatile private var player: MediaPlayer? = null

    val isPlaying: Boolean get() = job?.isActive == true

    fun stop() {
        job?.cancel()
        job = null
        runCatching { player?.release() }
        player = null
    }

    /** 朗读整段文本；config 是全局语音配置（设置音色即播放音色）。 */
    fun play(text: String, config: SpeechProviderConfig) {
        stop()
        val chunks = ReadAloudChunker.chunk(text)
        if (chunks.isEmpty()) return
        onStatus("正在朗读…")
        job = scope.launch(Dispatchers.IO) {
            try {
                val provider = SpeechProviderFactory.outputProvider(config)
                // 预取管线：下一块在当前块播放时合成，块间不等。
                var next = async { audioFile(chunks[0], config, provider) }
                for (index in chunks.indices) {
                    val file = next.await()
                    if (index + 1 < chunks.size) {
                        next = async { audioFile(chunks[index + 1], config, provider) }
                    }
                    playFile(file)
                }
                withContext(Dispatchers.Main) { onStatus("") }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                withContext(Dispatchers.Main) {
                    onStatus(SpeechHumanError.message(error, "朗读没成功，点朗读再试一次"))
                }
            }
        }
    }

    private suspend fun audioFile(
        chunk: String,
        config: SpeechProviderConfig,
        provider: SpeechOutputProvider,
    ): File {
        val cacheDir = File(appContext.cacheDir, "read-aloud").apply { mkdirs() }
        val key = ReadAloudChunker.cacheKey(config.presetId, config.voice, chunk)
        cacheDir.listFiles()?.firstOrNull { it.name.startsWith(key) && it.length() > 0 }
            ?.let { return it }
        val audio = provider.synthesize(chunk, config)
        val format = SpeechAudioFormatSniffer.sniff(audio.bytes)
            ?: throw IllegalStateException("朗读没返回可播放的音频，点朗读再试一次")
        val file = File(cacheDir, key + format.suffix)
        file.writeBytes(audio.bytes)
        return file
    }

    private suspend fun playFile(file: File) = suspendCancellableCoroutine<Unit> { continuation ->
        val mediaPlayer = MediaPlayer()
        player = mediaPlayer
        continuation.invokeOnCancellation {
            runCatching { mediaPlayer.release() }
            if (player === mediaPlayer) player = null
        }
        try {
            mediaPlayer.setDataSource(file.absolutePath)
            mediaPlayer.setOnCompletionListener {
                it.release()
                if (player === it) player = null
                if (continuation.isActive) continuation.resume(Unit)
            }
            mediaPlayer.setOnErrorListener { mp, _, _ ->
                mp.release()
                if (player === mp) player = null
                if (continuation.isActive) {
                    continuation.resumeWith(
                        Result.failure(IllegalStateException("这段朗读播不出来，点朗读再试一次"))
                    )
                }
                true
            }
            mediaPlayer.prepare()
            mediaPlayer.start()
        } catch (error: Throwable) {
            runCatching { mediaPlayer.release() }
            if (player === mediaPlayer) player = null
            if (continuation.isActive) continuation.resumeWith(Result.failure(error))
        }
    }
}
