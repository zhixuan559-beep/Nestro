package app.nestro.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第 6 轮：派活前置检查按依赖顺序报第一道缺口——配对 → 环境。 */
/** 第 7 轮：授权不再是前置条件——配对成功时系统已自动发本次任务授权。 */
class PhoneAgentDispatchGateTest {

    @Test
    fun allReadyWhenPairingAndEnvironmentAreOn() {
        assertEquals(
            PhoneAgentDispatchGate.READY,
            resolvePhoneAgentDispatchGate(
                helperConnected = true,
                environmentActive = true
            )
        )
    }

    @Test
    fun missingPairingWinsOverEnvironment() {
        assertEquals(
            PhoneAgentDispatchGate.MISSING_PAIRING,
            resolvePhoneAgentDispatchGate(
                helperConnected = false,
                environmentActive = false
            )
        )
    }

    @Test
    fun missingPairingEvenWhenEnvironmentIsActive() {
        assertEquals(
            PhoneAgentDispatchGate.MISSING_PAIRING,
            resolvePhoneAgentDispatchGate(
                helperConnected = false,
                environmentActive = true
            )
        )
    }

    @Test
    fun missingEnvironmentWhenPairingIsDone() {
        assertEquals(
            PhoneAgentDispatchGate.MISSING_ENVIRONMENT,
            resolvePhoneAgentDispatchGate(
                helperConnected = true,
                environmentActive = false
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
    }
}

/** 三步配对进度由真实状态推导（第 8 轮：不再用「点过按钮」当作已开的证据）。 */
class PhoneAgentPairingProgressTest {

    @Test
    fun nothingDoneAtStart() {
        val progress = resolvePairingProgress(PairingDeviceState())
        assertEquals(PairingStep.DEV_OPTIONS, progress.currentStep)
        assertEquals(false, progress.allDone)
    }

    @Test
    fun devOptionsOnAloneLeavesWirelessDebugStep() {
        val progress = resolvePairingProgress(
            PairingDeviceState(developerOptionsEnabled = true)
        )
        assertEquals(true, progress.devOptionsDone)
        assertEquals(false, progress.wirelessDebugDone)
        assertEquals(PairingStep.WIRELESS_DEBUG, progress.currentStep)
    }

    @Test
    fun wirelessDebuggingOnJumpsStraightToCodeEntry() {
        // 第 8 轮 Adrian 真机用例：开发者选项与无线调试都已开着，引导流必须直达输码步，
        // 全程不出现「去开启开发者选项/无线调试」的步骤。
        val progress = resolvePairingProgress(
            PairingDeviceState(
                developerOptionsEnabled = true,
                wirelessDebuggingEnabled = true,
            )
        )
        assertEquals(true, progress.devOptionsDone)
        assertEquals(true, progress.wirelessDebugDone)
        assertEquals(false, progress.pairedDone)
        assertEquals(PairingStep.ENTER_CODE, progress.currentStep)
    }

    @Test
    fun pairingPageOpenImpliesFirstTwoStepsEvenWhenSystemFlagIsOff() {
        // 个别 ROM 的 adb_wifi_enabled 可能不准：配对页正开着（NSD 可见）本身就是
        // 无线调试已开的地面真相，第 1、2 步同时算完成。
        val progress = resolvePairingProgress(
            PairingDeviceState(pairingPorts = listOf(12345))
        )
        assertEquals(true, progress.devOptionsDone)
        assertEquals(true, progress.wirelessDebugDone)
        assertEquals(false, progress.pairedDone)
        assertEquals(PairingStep.ENTER_CODE, progress.currentStep)
    }

    @Test
    fun connectServiceVisibleImpliesWirelessDebuggingOn() {
        val progress = resolvePairingProgress(
            PairingDeviceState(connectPorts = listOf(12346), adbReachable = true)
        )
        assertEquals(true, progress.devOptionsDone)
        assertEquals(true, progress.wirelessDebugDone)
        assertEquals(PairingStep.ENTER_CODE, progress.currentStep)
    }

    @Test
    fun helperConnectedMeansAllDone() {
        val progress = resolvePairingProgress(
            PairingDeviceState(helperConnected = true)
        )
        assertEquals(true, progress.allDone)
        assertEquals(PairingStep.ENTER_CODE, progress.currentStep)
    }
}
