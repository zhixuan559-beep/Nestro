package app.nestro.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第 6 轮：派活前置检查按依赖顺序报第一道缺口——配对 → 环境 → 授权。 */
class PhoneAgentDispatchGateTest {

    @Test
    fun allReadyWhenEverythingIsOn() {
        assertEquals(
            PhoneAgentDispatchGate.READY,
            resolvePhoneAgentDispatchGate(
                helperConnected = true,
                environmentActive = true,
                hasValidGrant = true
            )
        )
    }

    @Test
    fun missingPairingWinsOverEnvironmentAndGrant() {
        assertEquals(
            PhoneAgentDispatchGate.MISSING_PAIRING,
            resolvePhoneAgentDispatchGate(
                helperConnected = false,
                environmentActive = false,
                hasValidGrant = false
            )
        )
    }

    @Test
    fun missingPairingEvenWhenEnvironmentIsActive() {
        assertEquals(
            PhoneAgentDispatchGate.MISSING_PAIRING,
            resolvePhoneAgentDispatchGate(
                helperConnected = false,
                environmentActive = true,
                hasValidGrant = true
            )
        )
    }

    @Test
    fun missingEnvironmentWhenPairingIsDone() {
        assertEquals(
            PhoneAgentDispatchGate.MISSING_ENVIRONMENT,
            resolvePhoneAgentDispatchGate(
                helperConnected = true,
                environmentActive = false,
                hasValidGrant = false
            )
        )
    }

    @Test
    fun missingGrantWhenPairingAndEnvironmentAreOn() {
        assertEquals(
            PhoneAgentDispatchGate.MISSING_GRANT,
            resolvePhoneAgentDispatchGate(
                helperConnected = true,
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
            PhoneAgentDispatchGate.MISSING_PAIRING.guidance().contains("配对")
        )
        assertTrue(
            PhoneAgentDispatchGate.MISSING_ENVIRONMENT.guidance().contains("手机控制页")
        )
        assertTrue(PhoneAgentDispatchGate.MISSING_GRANT.guidance().contains("授权"))
    }
}

/** 三步配对进度由事实推导：端口发现、助手连接、用户点过开发者选项按钮。 */
class PhoneAgentPairingProgressTest {

    @Test
    fun nothingDoneAtStart() {
        val progress = resolvePairingProgress(
            helperConnected = false, pairingPortsFound = false, devOptionsOpened = false
        )
        assertEquals(PairingStep.DEV_OPTIONS, progress.currentStep)
        assertEquals(false, progress.allDone)
    }

    @Test
    fun devOptionsOpenedCompletesFirstStepOnly() {
        val progress = resolvePairingProgress(
            helperConnected = false, pairingPortsFound = false, devOptionsOpened = true
        )
        assertEquals(true, progress.devOptionsDone)
        assertEquals(false, progress.wirelessDebugDone)
        assertEquals(PairingStep.WIRELESS_DEBUG, progress.currentStep)
    }

    @Test
    fun pairingPortsFoundCompletesFirstTwoSteps() {
        // 发现配对端口说明开发者选项已开且配对页正开着，第 1、2 步同时算完成。
        val progress = resolvePairingProgress(
            helperConnected = false, pairingPortsFound = true, devOptionsOpened = false
        )
        assertEquals(true, progress.devOptionsDone)
        assertEquals(true, progress.wirelessDebugDone)
        assertEquals(false, progress.pairedDone)
        assertEquals(PairingStep.ENTER_CODE, progress.currentStep)
    }

    @Test
    fun helperConnectedMeansAllDone() {
        val progress = resolvePairingProgress(
            helperConnected = true, pairingPortsFound = false, devOptionsOpened = false
        )
        assertEquals(true, progress.allDone)
        assertEquals(PairingStep.ENTER_CODE, progress.currentStep)
    }
}
