package app.nestro.phone

import org.junit.Assert.assertEquals
import org.junit.Test

/** 第 6 轮：横幅只看配对与环境，无障碍整套已删除。 */
class PhoneAgentBannerTest {

    @Test
    fun nonHomePagesHideBanner() {
        assertEquals(
            PhoneAgentBannerState.HIDDEN,
            resolvePhoneAgentBanner(page = "settings", helperConnected = false, environmentActive = false)
        )
    }

    @Test
    fun readyPairingAndEnvironmentHideBanner() {
        assertEquals(
            PhoneAgentBannerState.HIDDEN,
            resolvePhoneAgentBanner(page = "chat", helperConnected = true, environmentActive = true)
        )
    }

    @Test
    fun missingPairingWinsOverMissingEnvironment() {
        assertEquals(
            PhoneAgentBannerState.MISSING_PAIRING,
            resolvePhoneAgentBanner(page = "home", helperConnected = false, environmentActive = false)
        )
    }

    @Test
    fun missingPairingWithEnvironmentActiveStillShowsBanner() {
        assertEquals(
            PhoneAgentBannerState.MISSING_PAIRING,
            resolvePhoneAgentBanner(page = "home", helperConnected = false, environmentActive = true)
        )
    }

    @Test
    fun missingEnvironmentWithPairingDoneShowsEnvironmentBanner() {
        assertEquals(
            PhoneAgentBannerState.MISSING_ENVIRONMENT,
            resolvePhoneAgentBanner(page = "home", helperConnected = true, environmentActive = false)
        )
    }

    /** 第17轮④：操作中横幅恒隐藏——断连/重连/环境缺失都不播报。 */
    @Test
    fun operatingAlwaysHidesBanner() {
        for (helperConnected in listOf(true, false)) {
            for (environmentActive in listOf(true, false)) {
                for (paired in listOf(true, false)) {
                    assertEquals(
                        PhoneAgentBannerState.HIDDEN,
                        resolvePhoneAgentBanner(
                            page = "chat",
                            helperConnected = helperConnected,
                            environmentActive = environmentActive,
                            paired = paired,
                            operating = true,
                        )
                    )
                }
            }
        }
    }

    @Test
    fun pairedButHelperDisconnectedShowsPairedDisconnectedInsteadOfMissingPairing() {
        assertEquals(
            PhoneAgentBannerState.PAIRED_DISCONNECTED,
            resolvePhoneAgentBanner(
                page = "home",
                helperConnected = false,
                environmentActive = false,
                paired = true,
            )
        )
    }
}
