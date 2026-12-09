package app.nestro.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class Round16SpeechChainTest {

    private fun cfg(presetId: String, apiKey: String = "sk-test"): SpeechProviderConfig {
        val p = SpeechProviderPresetCatalog.byId(presetId)!!
        return SpeechProviderConfig(
            providerId = p.id,
            baseUrl = p.baseUrl,
            apiKey = apiKey,
            model = p.model,
            presetId = p.id
        )
    }

    @Test
    fun deepseekTtsDerivesAsr() {
        val tts = cfg("deepseek-tts")
        val asr = SpeechCrossSlotPolicy.resolve(SpeechPresetKind.ASR, null, null, tts)
        assertTrue(asr != null)
        assertEquals("deepseek-asr", asr!!.presetId)
        assertEquals("deepseek-asr", asr.inputModel)
        assertEquals("sk-test", asr.apiKey)
    }

    @Test
    fun deepseekAsrDerivesTtsVoiceStella() {
        val asr = cfg("deepseek-asr")
        val tts = SpeechCrossSlotPolicy.resolve(SpeechPresetKind.TTS, null, null, asr)
        assertTrue(tts != null)
        assertEquals("stella", tts!!.voice)
        assertEquals("deepseek-tts", tts.presetId)
    }

    @Test
    fun dashscopeDerivesBothWays() {
        val tts = cfg("dashscope-tts")
        val asr = SpeechCrossSlotPolicy.resolve(SpeechPresetKind.ASR, null, null, tts)
        assertTrue(asr != null)
        assertEquals("dashscope-asr", asr!!.presetId)

        val asr2 = cfg("dashscope-asr")
        val tts2 = SpeechCrossSlotPolicy.resolve(SpeechPresetKind.TTS, null, null, asr2)
        assertTrue(tts2 != null)
        assertEquals("dashscope-tts", tts2!!.presetId)
    }

    @Test
    fun assemblyAiTtsCannotDeriveAsr() {
        val tts = cfg("assemblyai-tts")
        val asr = SpeechCrossSlotPolicy.resolve(SpeechPresetKind.ASR, null, null, tts)
        assertNull(asr)
    }

    @Test
    fun allEmptyResolveNull() {
        assertNull(SpeechCrossSlotPolicy.resolve(SpeechPresetKind.ASR, null, null, null))
    }

    @Test
    fun slotWinsOverLegacyAndDerive() {
        val slot = cfg("openai-asr", "sk-slot")
        val legacy = cfg("deepseek-asr", "sk-legacy")
        val other = cfg("deepseek-tts", "sk-other")
        val r = SpeechCrossSlotPolicy.resolve(SpeechPresetKind.ASR, slot, legacy, other)
        assertEquals("sk-slot", r!!.apiKey)
    }

    @Test
    fun deriveWinsOverLegacy() {
        // 第18轮：旧单份配置排最后，不能盖住跨槽推导的当前厂家/音色。
        val legacy = cfg("deepseek-asr", "sk-legacy")
        val other = cfg("deepseek-tts", "sk-other")
        val r = SpeechCrossSlotPolicy.resolve(SpeechPresetKind.ASR, null, legacy, other)
        assertEquals("sk-other", r!!.apiKey)
    }

    @Test
    fun deriveCarriesSelectedVoice() {
        // 第18轮：源槽选了 tide（男声），推导 TTS 必须带 tide，不回默认 stella。
        val asr = cfg("deepseek-asr").copy(voice = "tide")
        val tts = SpeechCrossSlotPolicy.resolve(SpeechPresetKind.TTS, null, null, asr)
        assertEquals("tide", tts!!.voice)
    }

    // 音频嗅探
    @Test
    fun sniffWav() {
        val b = "RIFF____WAVEfmt ".toByteArray(Charsets.US_ASCII)
        assertEquals(SpeechAudioFormat.WAV, SpeechAudioFormatSniffer.sniff(b))
    }

    @Test
    fun sniffMp3Id3AndFrame() {
        val id3 = "ID3\u0004\u0000".toByteArray(Charsets.US_ASCII)
        assertEquals(SpeechAudioFormat.MP3, SpeechAudioFormatSniffer.sniff(id3))
        val frame = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x00, 0x00)
        assertEquals(SpeechAudioFormat.MP3, SpeechAudioFormatSniffer.sniff(frame))
    }

    @Test
    fun sniffOgg() {
        val b = "OggS\u0000\u0002".toByteArray(Charsets.US_ASCII)
        assertEquals(SpeechAudioFormat.OGG, SpeechAudioFormatSniffer.sniff(b))
    }

    @Test
    fun sniffFlac() {
        val b = "fLaC\u0000\u0000".toByteArray(Charsets.US_ASCII)
        assertEquals(SpeechAudioFormat.FLAC, SpeechAudioFormatSniffer.sniff(b))
    }

    @Test
    fun sniffM4a() {
        val b = "\u0000\u0000\u0000\u0018ftypM4A ".toByteArray(Charsets.ISO_8859_1)
        assertEquals(SpeechAudioFormat.M4A, SpeechAudioFormatSniffer.sniff(b))
    }

    @Test
    fun sniffNulls() {
        assertNull(SpeechAudioFormatSniffer.sniff(ByteArray(0)))
        assertNull(SpeechAudioFormatSniffer.sniff(byteArrayOf(1, 2)))
        val json = "{\"error\":\"x\"}".toByteArray(Charsets.US_ASCII)
        assertNull(SpeechAudioFormatSniffer.sniff(json))
        val junk = byteArrayOf(0x12, 0x34, 0x56, 0x78, 0x7F, 0x00)
        assertNull(SpeechAudioFormatSniffer.sniff(junk))
    }

    // 人话错误
    @Test
    fun humanErrorEnglishFallsBack() {
        val e = RuntimeException("Prepare failed.: status=0x1")
        val m = SpeechHumanError.message(e, "语音服务暂时不可用")
        assertEquals("语音服务暂时不可用", m)
        assertFalse(m.contains("status="))
    }

    @Test
    fun humanErrorChinesePasses() {
        val e = RuntimeException("网络连接超时，请稍后重试")
        assertEquals("网络连接超时，请稍后重试", SpeechHumanError.message(e, "兜底"))
    }
}
