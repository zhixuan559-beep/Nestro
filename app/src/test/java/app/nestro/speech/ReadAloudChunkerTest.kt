package app.nestro.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadAloudChunkerTest {

    @Test
    fun firstChunkShortRestLonger() {
        val text = (1..30).joinToString("") { "这是第${it}句话，内容不长。" }
        val chunks = ReadAloudChunker.chunk(text)
        assertTrue(chunks.isNotEmpty())
        assertTrue("首块≤60 实际=${chunks.first().length}", chunks.first().length <= 60)
        assertTrue(chunks.drop(1).all { it.length <= 180 })
    }

    @Test
    fun longSentenceHardCutNoLoss() {
        val text = "字".repeat(500)
        val chunks = ReadAloudChunker.chunk(text)
        assertEquals(text, chunks.joinToString(""))
        assertTrue(chunks.first().length <= 60)
    }

    @Test
    fun emptyTextNoChunks() {
        assertEquals(emptyList<String>(), ReadAloudChunker.chunk("  \n "))
    }

    @Test
    fun cacheKeyIncludesVoice() {
        val a = ReadAloudChunker.cacheKey("deepseek-tts", "stella", "你好")
        val b = ReadAloudChunker.cacheKey("deepseek-tts", "tide", "你好")
        assertNotEquals(a, b)
        assertEquals(a, ReadAloudChunker.cacheKey("deepseek-tts", "stella", "你好"))
    }
}
