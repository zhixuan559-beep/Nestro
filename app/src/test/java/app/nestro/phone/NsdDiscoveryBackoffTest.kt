package app.nestro.phone

import app.nestro.phone.virtualdisplay.mika.adb.nsdDiscoveryBackoffMs
import org.junit.Assert.assertEquals
import org.junit.Test

/** 第十一轮配对修复：NSD 发现失败指数退避，不空转撞 FAILURE_MAX_LIMIT。 */
class NsdDiscoveryBackoffTest {
    @Test
    fun backoffGrowsAndCaps() {
        assertEquals(4_000L, nsdDiscoveryBackoffMs(0))
        assertEquals(8_000L, nsdDiscoveryBackoffMs(1))
        assertEquals(16_000L, nsdDiscoveryBackoffMs(2))
        assertEquals(30_000L, nsdDiscoveryBackoffMs(3))
        assertEquals(30_000L, nsdDiscoveryBackoffMs(10))
    }
}
