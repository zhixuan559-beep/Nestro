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
