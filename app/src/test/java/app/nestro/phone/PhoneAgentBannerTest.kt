package app.nestro.phone

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneAgentBannerTest {

    @Test
    fun firstRunNotDoneHidesBanner() {
        assertEquals(
            PhoneAgentBannerState.HIDDEN,
            resolvePhoneAgentBanner(firstRunDone = false, page = "home", environmentActive = false, accessibilityEnabled = false)
        )
    }

    @Test
    fun nonHomePagesHideBanner() {
        assertEquals(
            PhoneAgentBannerState.HIDDEN,
            resolvePhoneAgentBanner(firstRunDone = true, page = "settings", environmentActive = false, accessibilityEnabled = false)
        )
    }

    @Test
    fun readyEnvironmentAndAccessibilityHideBanner() {
        assertEquals(
            PhoneAgentBannerState.HIDDEN,
            resolvePhoneAgentBanner(firstRunDone = true, page = "chat", environmentActive = true, accessibilityEnabled = true)
        )
    }

    @Test
    fun missingAccessibilityWinsOverMissingEnvironment() {
        assertEquals(
            PhoneAgentBannerState.MISSING_ACCESSIBILITY,
            resolvePhoneAgentBanner(firstRunDone = true, page = "home", environmentActive = false, accessibilityEnabled = false)
        )
    }

    @Test
    fun missingAccessibilityWithEnvironmentActiveStillShowsBanner() {
        assertEquals(
            PhoneAgentBannerState.MISSING_ACCESSIBILITY,
            resolvePhoneAgentBanner(firstRunDone = true, page = "home", environmentActive = true, accessibilityEnabled = false)
        )
    }

    @Test
    fun missingEnvironmentWithAccessibilityOnShowsEnvironmentBanner() {
        assertEquals(
            PhoneAgentBannerState.MISSING_ENVIRONMENT,
            resolvePhoneAgentBanner(firstRunDone = true, page = "home", environmentActive = false, accessibilityEnabled = true)
        )
    }
}
