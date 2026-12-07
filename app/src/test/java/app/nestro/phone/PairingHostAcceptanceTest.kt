package app.nestro.phone

import app.nestro.phone.virtualdisplay.mika.adb.isAcceptablePairingHost
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/** 第12轮：配对服务广播在 VPN/隧道接口（172.19.0.1）时也必须认，不许滤掉本机服务。 */
class PairingHostAcceptanceTest {
    @Test
    fun vpnTunnelAndPrivateHostsAreAccepted() {
        assertTrue(isAcceptablePairingHost(InetAddress.getByName("172.19.0.1")) { emptyList() })
        assertTrue(isAcceptablePairingHost(InetAddress.getByName("192.168.1.8")) { emptyList() })
        assertTrue(isAcceptablePairingHost(InetAddress.getByName("127.0.0.1")) { emptyList() })
        assertTrue(isAcceptablePairingHost(InetAddress.getByName("169.254.1.2")) { emptyList() })
    }

    @Test
    fun publicHostOnlyAcceptedWhenItIsALocalInterfaceAddress() {
        val host = InetAddress.getByName("203.0.113.7")
        assertFalse(isAcceptablePairingHost(host) { emptyList() })
        assertTrue(isAcceptablePairingHost(host) { listOf(host) })
        assertFalse(isAcceptablePairingHost(null) { emptyList() })
    }
}
