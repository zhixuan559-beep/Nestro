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
        // CGNAT 100.64.0.0/10
        assertTrue(isAcceptablePairingHost(InetAddress.getByName("100.64.0.1")) { emptyList() })
        assertTrue(isAcceptablePairingHost(InetAddress.getByName("100.127.255.254")) { emptyList() })
        // Fake-IP 198.18.0.0/15
        assertTrue(isAcceptablePairingHost(InetAddress.getByName("198.18.0.1")) { emptyList() })
        assertTrue(isAcceptablePairingHost(InetAddress.getByName("198.19.255.254")) { emptyList() })
        // IPv6 ULA fc00::/7
        assertTrue(isAcceptablePairingHost(InetAddress.getByName("fc00::1")) { emptyList() })
        assertTrue(isAcceptablePairingHost(InetAddress.getByName("fd12:3456:789a::1")) { emptyList() })
    }

    @Test
    fun outOfRangeTunnelSubnetsAreNotAcceptedUnlessOnLocalInterface() {
        listOf("100.63.255.254", "100.128.0.1", "198.17.255.254", "198.20.0.1", "2001:db8::1").forEach { ip ->
            val host = InetAddress.getByName(ip)
            assertFalse("不应无条件放行 $ip", isAcceptablePairingHost(host) { emptyList() })
            assertTrue("命中本机网卡时应放行 $ip", isAcceptablePairingHost(host) { listOf(host) })
        }
    }

    @Test
    fun publicHostOnlyAcceptedWhenItIsALocalInterfaceAddress() {
        val host = InetAddress.getByName("203.0.113.7")
        assertFalse(isAcceptablePairingHost(host) { emptyList() })
        assertTrue(isAcceptablePairingHost(host) { listOf(host) })
        assertFalse(isAcceptablePairingHost(null) { emptyList() })
    }
}
