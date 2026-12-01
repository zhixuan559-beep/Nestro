package app.nestro.phone.virtualdisplay.mika

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第 4 轮第 2 项②：虚拟屏画面停滞判定（纯函数）。 */
class VirtualFrameStaleTest {

    @Test
    fun neverReceivedFrameIsNotStale() {
        // 从未收到过不算停，等首帧。
        assertFalse(isVirtualFrameStale(lastFrameAtMillis = 0, nowMillis = 10_000))
    }

    @Test
    fun recentFrameIsNotStale() {
        assertFalse(isVirtualFrameStale(lastFrameAtMillis = 1_000, nowMillis = 2_500))
    }

    @Test
    fun frameOlderThanThresholdIsStale() {
        assertTrue(isVirtualFrameStale(lastFrameAtMillis = 1_000, nowMillis = 3_001))
    }

    @Test
    fun frameExactlyAtThresholdIsNotStale() {
        // 超过阈值才算停，恰好等于阈值不算。
        assertFalse(
            isVirtualFrameStale(
                lastFrameAtMillis = 1_000,
                nowMillis = 1_000 + VIRTUAL_FRAME_STALE_THRESHOLD_MS
            )
        )
    }

    @Test
    fun tenFpsFrameGapIsNotStale() {
        // 10fps 正常帧间隔 100ms，远小于阈值，不许误报。
        assertFalse(isVirtualFrameStale(lastFrameAtMillis = 1_000, nowMillis = 1_100))
    }

    @Test
    fun customThresholdIsHonored() {
        assertFalse(isVirtualFrameStale(lastFrameAtMillis = 1_000, nowMillis = 1_400, thresholdMs = 500))
        assertTrue(isVirtualFrameStale(lastFrameAtMillis = 1_000, nowMillis = 1_600, thresholdMs = 500))
    }
}
