package app.nestro.phone

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 第 7 轮：配对成功时系统自动发一次本次任务授权（2 小时），用户不再另点授权开关。
 * 发放与过期只认时间，不认界面。
 */
@RunWith(AndroidJUnit4::class)
class PhoneAgentGrantStoreTest {

    private val prefs by lazy {
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("test_phone_grant_store", Context.MODE_PRIVATE)
    }

    @Before
    fun clearGrants() {
        prefs.edit().clear().commit()
    }

    @Test
    fun noGrantBeforePairing() {
        assertFalse(PhoneAgentGrantStore.hasValidGrant(prefs, nowMillis = 1_000L))
    }

    @Test
    fun grantSessionMakesGrantValidForTwoHours() {
        PhoneAgentGrantStore.grantSession(prefs, nowMillis = 1_000L)
        assertTrue(PhoneAgentGrantStore.hasValidGrant(prefs, nowMillis = 1_000L))
        assertTrue(
            PhoneAgentGrantStore.hasValidGrant(
                prefs,
                nowMillis = 1_000L + PhoneAgentGrantStore.SESSION_GRANT_DURATION_MILLIS - 1L
            )
        )
    }

    @Test
    fun grantSessionExpiresAfterTwoHours() {
        PhoneAgentGrantStore.grantSession(prefs, nowMillis = 1_000L)
        assertFalse(
            PhoneAgentGrantStore.hasValidGrant(
                prefs,
                nowMillis = 1_000L + PhoneAgentGrantStore.SESSION_GRANT_DURATION_MILLIS
            )
        )
    }
}
