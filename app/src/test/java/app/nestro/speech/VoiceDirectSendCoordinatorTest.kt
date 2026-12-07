package app.nestro.speech

import app.nestro.data.VoiceMessageMarker
import app.nestro.data.VoiceMessageState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 第十一轮第 3 项：松手即气泡（转写未回时 pending 已在）、回填触发回复、
 * 失败保留气泡（failed 态）、没配 ASR 置 no-asr、录音格式断言。
 */
class VoiceDirectSendCoordinatorTest {

    private fun silentWav(seconds: Int = 1): ByteArray {
        val pcm = ByteArray(16_000 * 2 * seconds)
        return SpeechWavCodec.encode(pcm)
    }

    @Test
    fun wavFormatMatchesAsrRequirements() {
        val wav = silentWav(120)
        // 16 kHz 单声道 PCM16：44 字节头 + 32000 字节/秒；120 秒 ≈3.84MB < DeepSeek 8MiB。
        assertEquals(44 + 16_000 * 2 * 120, wav.size)
        assertTrue(wav.size <= 8 * 1024 * 1024)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals(120_000L, voiceDurationMsFromWav(wav))
        assertEquals(1000L, voiceDurationMsFromWav(silentWav(1)))
    }

    @Test
    fun bubbleExistsBeforeTranscriptionReturnsThenBackfillsAndTriggersReply() = runBlocking {
        val updates = CopyOnWriteArrayList<String>()
        val replies = CopyOnWriteArrayList<String>()
        val job = Job()
        val coordinator = VoiceDirectSendCoordinator(
            scope = CoroutineScope(job + Dispatchers.Default),
            transcribe = { delay(300); "明天开会" },
            onMessageUpdated = { _, content -> updates += content },
            onTranscriptReady = { _, transcript -> replies += transcript }
        )
        // 调用方松手时先放 pending 气泡——转写返回前气泡已在且无转写文本。
        val bubble = VoiceMessageMarker.encode(1000, VoiceMessageState.PENDING, "m1.wav", "")
        assertEquals(VoiceMessageState.PENDING, VoiceMessageMarker.parse(bubble)!!.state)
        coordinator.transcribeInBackground("m1", 1000, "m1.wav", silentWav())
        delay(100)
        assertTrue("转写未回时不许回填/触发回复", updates.isEmpty() && replies.isEmpty())
        job.children.forEach { it.join() }
        val done = VoiceMessageMarker.parse(updates.single())!!
        assertEquals(VoiceMessageState.DONE, done.state)
        assertEquals("明天开会", done.transcript)
        assertEquals(listOf("明天开会"), replies.toList())
        job.cancel()
    }

    @Test
    fun failureKeepsBubbleInFailedState() = runBlocking {
        val updates = CopyOnWriteArrayList<String>()
        val job = Job()
        val coordinator = VoiceDirectSendCoordinator(
            scope = CoroutineScope(job + Dispatchers.Default),
            transcribe = { throw IllegalStateException("网络异常") },
            onMessageUpdated = { _, content -> updates += content },
            onTranscriptReady = { _, _ -> error("失败不许触发回复") }
        )
        coordinator.transcribeInBackground("m2", 2000, "m2.wav", silentWav())
        job.children.forEach { it.join() }
        val failed = VoiceMessageMarker.parse(updates.single())!!
        assertEquals(VoiceMessageState.FAILED, failed.state)
        assertEquals("error", failed.failureReason)
        assertEquals("m2.wav", failed.audioFileName)
        job.cancel()
    }

    @Test
    fun noAsrConfiguredMarksNoAsrForHumanPrompt() = runBlocking {
        val updates = CopyOnWriteArrayList<String>()
        val job = Job()
        val coordinator = VoiceDirectSendCoordinator(
            scope = CoroutineScope(job + Dispatchers.Default),
            transcribe = { throw VoiceTranscriptionUnavailable("还没配置语音识别") },
            onMessageUpdated = { _, content -> updates += content },
            onTranscriptReady = { _, _ -> error("没配 ASR 不许触发回复") }
        )
        coordinator.transcribeInBackground("m3", 2000, "m3.wav", silentWav())
        job.children.forEach { it.join() }
        assertEquals("no-asr", VoiceMessageMarker.parse(updates.single())!!.failureReason)
        job.cancel()
    }
}
