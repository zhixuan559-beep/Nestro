package app.nestro.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第 4 轮第 2 项①：派活前置检查按依赖顺序报第一道缺口。 */
class PhoneAgentDispatchGateTest {

    @Test
    fun allReadyWhenEverythingIsOn() {
        assertEquals(
            PhoneAgentDispatchGate.READY,
            resolvePhoneAgentDispatchGate(
                accessibilityEnabled = true,
                environmentActive = true,
                hasValidGrant = true
            )
        )
    }

    @Test
    fun missingAccessibilityWinsOverEnvironmentAndGrant() {
        assertEquals(
            PhoneAgentDispatchGate.MISSING_ACCESSIBILITY,
            resolvePhoneAgentDispatchGate(
                accessibilityEnabled = false,
                environmentActive = false,
                hasValidGrant = false
            )
        )
    }

    @Test
    fun missingAccessibilityEvenWhenEnvironmentIsActive() {
        assertEquals(
            PhoneAgentDispatchGate.MISSING_ACCESSIBILITY,
            resolvePhoneAgentDispatchGate(
                accessibilityEnabled = false,
                environmentActive = true,
                hasValidGrant = true
            )
        )
    }

    @Test
    fun missingEnvironmentWhenAccessibilityIsOn() {
        assertEquals(
            PhoneAgentDispatchGate.MISSING_ENVIRONMENT,
            resolvePhoneAgentDispatchGate(
                accessibilityEnabled = true,
                environmentActive = false,
                hasValidGrant = false
            )
        )
    }

    @Test
    fun missingGrantWhenAccessibilityAndEnvironmentAreOn() {
        assertEquals(
            PhoneAgentDispatchGate.MISSING_GRANT,
            resolvePhoneAgentDispatchGate(
                accessibilityEnabled = true,
                environmentActive = true,
                hasValidGrant = false
            )
        )
    }

    @Test
    fun readyGateHasEmptyGuidance() {
        assertEquals("", PhoneAgentDispatchGate.READY.guidance())
    }

    @Test
    fun everyBlockedGateNamesWhereToEnable() {
        // 每道缺口的人话指引必须告诉用户去哪开，不许只说“不行”。
        assertTrue(
            PhoneAgentDispatchGate.MISSING_ACCESSIBILITY.guidance().contains("立即授权")
        )
        assertTrue(
            PhoneAgentDispatchGate.MISSING_ENVIRONMENT.guidance().contains("手机控制页")
        )
        assertTrue(PhoneAgentDispatchGate.MISSING_GRANT.guidance().contains("授权"))
    }
}
