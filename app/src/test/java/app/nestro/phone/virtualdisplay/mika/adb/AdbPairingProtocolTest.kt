package app.nestro.phone.virtualdisplay.mika.adb

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import javax.crypto.AEADBadTagException
import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * 第 5 项(ADB 无线调试通道)的协议层测试:不依赖真 adbd、不依赖模拟器 API 级别,
 * 全部跑在 JVM 单测(chunk 5)里——配对帧格式、AdbHosts 本机校验、错误分类、
 * SPAKE2 对本地假服务端、以及 AdbConnection 对本地假 adbd 的 exec 通道。
 */
class AdbPairingProtocolTest {

    // ---------- AdbPairing 帧格式 ----------

    @Test
    fun pairingPacketRoundTripPreservesTypeAndPayload() {
        val payload = "spake2-message".toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        AdbPairing.writePacket(out, AdbPairing.TYPE_SPAKE2, payload)
        val back = AdbPairing.readPacket(DataInputStream(ByteArrayInputStream(out.toByteArray())), AdbPairing.TYPE_SPAKE2)
        assertArrayEquals(payload, back)

        val info = ByteArray(AdbPairing.PEER_INFO_SIZE) { (it % 251).toByte() }
        val out2 = ByteArrayOutputStream()
        AdbPairing.writePacket(out2, AdbPairing.TYPE_PEER_INFO, info)
        val back2 = AdbPairing.readPacket(DataInputStream(ByteArrayInputStream(out2.toByteArray())), AdbPairing.TYPE_PEER_INFO)
        assertArrayEquals(info, back2)
    }

    @Test
    fun pairingPacketHeaderIsVersionTypeBigEndianLength() {
        val out = ByteArrayOutputStream()
        AdbPairing.writePacket(out, AdbPairing.TYPE_SPAKE2, byteArrayOf(1, 2, 3))
        val bytes = out.toByteArray()
        assertEquals(9, bytes.size)
        assertEquals(AdbPairing.VERSION, bytes[0])
        assertEquals(AdbPairing.TYPE_SPAKE2, bytes[1])
        assertArrayEquals(byteArrayOf(0, 0, 0, 3), bytes.copyOfRange(2, 6))
        assertArrayEquals(byteArrayOf(1, 2, 3), bytes.copyOfRange(6, 9))
    }

    @Test
    fun pairingReadReturnsNullOnCleanEof() {
        val got = AdbPairing.readPacket(DataInputStream(ByteArrayInputStream(ByteArray(0))), AdbPairing.TYPE_SPAKE2)
        assertNull(got)
    }

    @Test
    fun pairingReadRejectsWrongVersion() {
        val bytes = pairingHeader(version = 2, type = AdbPairing.TYPE_SPAKE2, len = 3) + byteArrayOf(1, 2, 3)
        val e = assertThrows(AdbPairingException::class.java) {
            AdbPairing.readPacket(DataInputStream(ByteArrayInputStream(bytes)), AdbPairing.TYPE_SPAKE2)
        }
        assertEquals(AdbPairingException.Reason.PROTOCOL, e.reason)
    }

    @Test
    fun pairingReadRejectsWrongType() {
        val out = ByteArrayOutputStream()
        AdbPairing.writePacket(out, AdbPairing.TYPE_PEER_INFO, byteArrayOf(1, 2, 3))
        val e = assertThrows(AdbPairingException::class.java) {
            AdbPairing.readPacket(DataInputStream(ByteArrayInputStream(out.toByteArray())), AdbPairing.TYPE_SPAKE2)
        }
        assertEquals(AdbPairingException.Reason.PROTOCOL, e.reason)
    }

    @Test
    fun pairingReadRejectsZeroLength() {
        val bytes = pairingHeader(version = AdbPairing.VERSION, type = AdbPairing.TYPE_SPAKE2, len = 0)
        val e = assertThrows(AdbPairingException::class.java) {
            AdbPairing.readPacket(DataInputStream(ByteArrayInputStream(bytes)), AdbPairing.TYPE_SPAKE2)
        }
        assertEquals(AdbPairingException.Reason.PROTOCOL, e.reason)
    }

    @Test
    fun pairingReadRejectsOversizedLength() {
        val bytes = pairingHeader(version = AdbPairing.VERSION, type = AdbPairing.TYPE_SPAKE2, len = AdbPairing.MAX_PAYLOAD + 1)
        val e = assertThrows(AdbPairingException::class.java) {
            AdbPairing.readPacket(DataInputStream(ByteArrayInputStream(bytes)), AdbPairing.TYPE_SPAKE2)
        }
        assertEquals(AdbPairingException.Reason.PROTOCOL, e.reason)
    }

    @Test
    fun pairingReadThrowsOnTruncatedPayload() {
        val bytes = pairingHeader(version = AdbPairing.VERSION, type = AdbPairing.TYPE_SPAKE2, len = 100) + byteArrayOf(1, 2, 3)
        assertThrows(EOFException::class.java) {
            AdbPairing.readPacket(DataInputStream(ByteArrayInputStream(bytes)), AdbPairing.TYPE_SPAKE2)
        }
    }

    // ---------- AdbHosts 本机校验 ----------

    @Test
    fun hostsAcceptLoopbackLiterals() {
        assertEquals("127.0.0.1", AdbHosts.ownAddress("127.0.0.1")?.hostAddress)
        assertEquals("127.0.0.1", AdbHosts.ownAddress("localhost")?.hostAddress)
        assertEquals("127.0.0.1", AdbHosts.ownAddress("LOCALHOST.")?.hostAddress)
        assertEquals("127.0.0.1", AdbHosts.ownAddress("  127.0.0.1  ")?.hostAddress)
        val v6 = AdbHosts.ownAddress("::1")
        assertNotNull(v6)
        assertTrue(v6!!.isLoopbackAddress)
        assertEquals("127.0.0.1", AdbHosts.ownAddress("::ffff:127.0.0.1")?.hostAddress)
        assertNotNull(AdbHosts.ownAddress("::1%1"))
    }

    @Test
    fun hostsRejectNonLocalAddresses() {
        assertNull(AdbHosts.ownAddress("8.8.8.8"))
        assertNull(AdbHosts.ownAddress("203.0.113.7"))
        assertNull(AdbHosts.ownAddress("192.0.2.55"))
    }

    @Test
    fun hostsRejectHostnamesWithoutDns() {
        assertNull(AdbHosts.ownAddress("example.com"))
        assertNull(AdbHosts.ownAddress("adb.local"))
    }

    @Test
    fun hostsRejectMalformedLiterals() {
        assertNull(AdbHosts.ownAddress(""))
        assertNull(AdbHosts.ownAddress("   "))
        assertNull(AdbHosts.ownAddress("127.1"))
        assertNull(AdbHosts.ownAddress("2130706433"))
        assertNull(AdbHosts.ownAddress("0x7f.0.0.1"))
        assertNull(AdbHosts.ownAddress("256.0.0.1"))
        assertNull(AdbHosts.ownAddress("127.0.0.1:5555"))
        assertNull(AdbHosts.ownAddress("[::1"))
        assertNull(AdbHosts.ownAddress("::1]"))
        assertNull(AdbHosts.ownAddress("::ffff:127.0.0.1%no-such-nic"))
        assertNull(AdbHosts.ownAddress("1.2.3.4.5"))
    }

    @Test
    fun hostsSocketAddressKeepsPortAndRefusesNonLocal() {
        val local = AdbHosts.ownSocketAddress("127.0.0.1", 5555)
        assertNotNull(local)
        assertEquals(5555, local!!.port)
        assertEquals("127.0.0.1", local.address.hostAddress)
        assertNull(AdbHosts.ownSocketAddress("8.8.8.8", 5555))
    }

    // ---------- AdbMessage 传输层帧 ----------

    @Test
    fun adbMessageEncodeDecodeRoundTrip() {
        val data = "device::ro.product.name=test;\u0000".toByteArray(Charsets.UTF_8)
        val msg = AdbMessage(AdbMessage.CNXN, AdbMessage.VERSION, 4096, data)
        val encoded = msg.encode()
        assertEquals(AdbMessage.HEADER_SIZE + data.size, encoded.size)
        // 24 字节小端头尾 4 字节是命令按位取反。
        val magic = ByteBuffer.wrap(encoded, 20, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
        assertEquals(AdbMessage.CNXN.inv(), magic)
        val back = AdbMessage.read(DataInputStream(ByteArrayInputStream(encoded)))
        assertNotNull(back)
        assertEquals(AdbMessage.CNXN, back!!.command)
        assertEquals(AdbMessage.VERSION, back.arg0)
        assertEquals(4096, back.arg1)
        assertArrayEquals(data, back.data)
    }

    @Test
    fun adbMessageReadReturnsNullOnCleanEof() {
        assertNull(AdbMessage.read(DataInputStream(ByteArrayInputStream(ByteArray(0)))))
    }

    @Test
    fun adbMessageReadRejectsBadMagic() {
        val encoded = AdbMessage(AdbMessage.CNXN, AdbMessage.VERSION, 4096).encode()
        encoded[20] = (encoded[20].toInt() xor 0xff).toByte()
        assertThrows(IOException::class.java) {
            AdbMessage.read(DataInputStream(ByteArrayInputStream(encoded)))
        }
    }

    @Test
    fun adbMessageReadRejectsOversizedLength() {
        val header = ByteBuffer.allocate(AdbMessage.HEADER_SIZE).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putInt(AdbMessage.CNXN).putInt(0).putInt(0).putInt(AdbMessage.MAX_PAYLOAD + 1)
            .putInt(0).putInt(AdbMessage.CNXN.inv()).array()
        assertThrows(IOException::class.java) {
            AdbMessage.read(DataInputStream(ByteArrayInputStream(header)))
        }
    }

    @Test
    fun adbMessageReadThrowsOnTruncatedPayload() {
        val data = ByteArray(10) { it.toByte() }
        val encoded = AdbMessage(AdbMessage.WRTE, 1, 2, data).encode()
        val truncated = encoded.copyOf(encoded.size - 5)
        assertThrows(EOFException::class.java) {
            AdbMessage.read(DataInputStream(ByteArrayInputStream(truncated)))
        }
    }

    @Test
    fun adbMessageChecksumVerification() {
        val data = "hello".toByteArray(Charsets.UTF_8)
        val good = AdbMessage(AdbMessage.WRTE, 1, 2, data).encode()
        val back = AdbMessage.read(DataInputStream(ByteArrayInputStream(good)), verifyChecksum = true)
        assertArrayEquals(data, back!!.data)

        val corrupt = good.copyOf()
        corrupt[AdbMessage.HEADER_SIZE] = (corrupt[AdbMessage.HEADER_SIZE].toInt() xor 0x01).toByte()
        assertThrows(IOException::class.java) {
            AdbMessage.read(DataInputStream(ByteArrayInputStream(corrupt)), verifyChecksum = true)
        }
        // 不核对校验和时照样读出(数据已变,但不断言内容)。
        val unchecked = AdbMessage.read(DataInputStream(ByteArrayInputStream(corrupt)), verifyChecksum = false)
        assertNotNull(unchecked)
    }

    @Test
    fun adbMessageName() {
        assertEquals("CNXN", AdbMessage.name(AdbMessage.CNXN))
        assertEquals("OKAY", AdbMessage.name(AdbMessage.OKAY))
        assertTrue(AdbMessage.name(0x12345678).startsWith("0x"))
    }

    // ---------- SPAKE2:口令相同才谈得拢 ----------

    @Test
    fun spake2SamePasswordAgreesOnCipher() {
        val password = "123456".toByteArray(Charsets.UTF_8) + FIXED_EXPORTED
        val client = PairingAuth.client(password)
        val server = PairingAuth.server(password)
        client.initCipher(server.message)
        server.initCipher(client.message)

        val fromClient = client.encrypt("hello from client".toByteArray(Charsets.UTF_8))
        assertEquals("hello from client", server.decrypt(fromClient).toString(Charsets.UTF_8))
        val fromServer = server.encrypt("hello from server".toByteArray(Charsets.UTF_8))
        assertEquals("hello from server", client.decrypt(fromServer).toString(Charsets.UTF_8))
    }

    @Test
    fun spake2WrongPasswordFailsAuthentication() {
        val client = PairingAuth.client("123456".toByteArray(Charsets.UTF_8) + FIXED_EXPORTED)
        val server = PairingAuth.server("000000".toByteArray(Charsets.UTF_8) + FIXED_EXPORTED)
        client.initCipher(server.message)
        server.initCipher(client.message)
        val sealed = client.encrypt("peer info".toByteArray(Charsets.UTF_8))
        assertThrows(AEADBadTagException::class.java) { server.decrypt(sealed) }
    }

    // ---------- AdbPairing.pair 对本地假服务端 ----------

    @Test
    fun pairSucceedsAgainstFakeServer() {
        val server = FakePairingServer(serverCode = "123456")
        server.start()
        val clientTls = AdbTls(AdbIdentity.generate("test-client"), fixedExporter())
        val peer = AdbPairing(clientTls).pair("127.0.0.1", server.port, "123456", timeoutMs = 10_000)
        assertEquals(AdbPairing.PEER_DEVICE_GUID.toInt(), peer.type)
        assertEquals("test-guid", peer.data)
        server.join()
    }

    @Test
    fun pairWithWrongCodeThrowsWrongCode() {
        val server = FakePairingServer(serverCode = "000000")
        server.start()
        val clientTls = AdbTls(AdbIdentity.generate("test-client"), fixedExporter())
        val e = assertThrows(AdbPairingException::class.java) {
            AdbPairing(clientTls).pair("127.0.0.1", server.port, "123456", timeoutMs = 10_000)
        }
        assertEquals(AdbPairingException.Reason.WRONG_CODE, e.reason)
        server.join()
    }

    @Test
    fun pairToNonLocalHostThrowsNotLocal() {
        val clientTls = AdbTls(AdbIdentity.generate("test-client"), fixedExporter())
        val e = assertThrows(AdbPairingException::class.java) {
            AdbPairing(clientTls).pair("8.8.8.8", 1234, "123456", timeoutMs = 10_000)
        }
        assertEquals(AdbPairingException.Reason.NOT_LOCAL, e.reason)
    }

    @Test
    fun pairToClosedPortThrowsConnectFailed() {
        val clientTls = AdbTls(AdbIdentity.generate("test-client"), fixedExporter())
        val e = assertThrows(AdbPairingException::class.java) {
            AdbPairing(clientTls).pair("127.0.0.1", closedLoopbackPort(), "123456", timeoutMs = 10_000)
        }
        assertEquals(AdbPairingException.Reason.CONNECT_FAILED, e.reason)
    }

    // ---------- AdbConnection 对本地假 adbd ----------

    @Test
    fun connectionExecReadsOutputFromFakeAdbd() {
        val adbd = FakeAdbd(banner = "device::ro.product.name=test;", execOutput = "hello-adb\n")
        adbd.start()
        val clientTls = AdbTls(AdbIdentity.generate("test-client"), fixedExporter())
        AdbConnection.open("127.0.0.1", adbd.port, clientTls, timeoutMs = 10_000).use { conn ->
            assertEquals("device::ro.product.name=test;", conn.banner)
            assertEquals("hello-adb\n", conn.exec("echo hello-adb").readText())
        }
        adbd.join()
    }

    @Test
    fun connectionToNonLocalHostThrowsNotLocal() {
        val clientTls = AdbTls(AdbIdentity.generate("test-client"), fixedExporter())
        val e = assertThrows(AdbConnectionException::class.java) {
            AdbConnection.open("8.8.8.8", 1234, clientTls, timeoutMs = 10_000)
        }
        assertEquals(AdbConnectionException.Reason.NOT_LOCAL, e.reason)
    }

    @Test
    fun connectionRejectsLegacyAuth() {
        val adbd = FakePlainAdbd(AdbMessage(AdbMessage.AUTH, 1, 0))
        adbd.start()
        val clientTls = AdbTls(AdbIdentity.generate("test-client"), fixedExporter())
        val e = assertThrows(AdbConnectionException::class.java) {
            AdbConnection.open("127.0.0.1", adbd.port, clientTls, timeoutMs = 10_000)
        }
        assertEquals(AdbConnectionException.Reason.UNAUTHORIZED, e.reason)
        adbd.join()
    }

    @Test
    fun connectionRejectsUnexpectedFirstPacket() {
        val adbd = FakePlainAdbd(AdbMessage(AdbMessage.WRTE, 1, 0))
        adbd.start()
        val clientTls = AdbTls(AdbIdentity.generate("test-client"), fixedExporter())
        val e = assertThrows(AdbConnectionException::class.java) {
            AdbConnection.open("127.0.0.1", adbd.port, clientTls, timeoutMs = 10_000)
        }
        assertEquals(AdbConnectionException.Reason.PROTOCOL, e.reason)
        adbd.join()
    }

    // ---------- 假服务端 ----------

    private companion object {
        /** 假导出密钥:客户端与服务端注入同一个,口令(配对码 + 导出密钥)才能对上。 */
        val FIXED_EXPORTED: ByteArray = ByteArray(64) { it.toByte() }

        fun fixedExporter(): KeyingMaterialExporter =
            KeyingMaterialExporter { _, _, _ -> FIXED_EXPORTED.copyOf() }

        fun loopback(): InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

        fun closedLoopbackPort(): Int {
            val s = ServerSocket(0, 1, loopback())
            val port = s.localPort
            s.close()
            return port
        }

        private fun pairingHeader(version: Byte, type: Byte, len: Int): ByteArray =
            ByteBuffer.allocate(6).put(version).put(type).putInt(len).array()
    }

    /** 只会配对流程的假 adbd:TLS 1.3 + SPAKE2,口令 = 配对码 + [FIXED_EXPORTED]。 */
    private class FakePairingServer(private val serverCode: String, private val guid: String = "test-guid") {
        private val serverSocket = ServerSocket(0, 1, loopback())
        val port: Int = serverSocket.localPort
        private val serverTls = AdbTls(AdbIdentity.generate("test-server"), fixedExporter())
        private lateinit var worker: Thread

        @Volatile
        private var failure: Throwable? = null

        fun start() {
            worker = thread(name = "fake-pairing-server") {
                try {
                    serverSocket.use { ss ->
                        val plain = ss.accept()
                        plain.soTimeout = 10_000
                        val tlsSocket = serverTls.wrap(plain, InetSocketAddress("127.0.0.1", port), client = false)
                        tlsSocket.use {
                            val input = DataInputStream(it.inputStream)
                            val output = it.outputStream
                            val clientMsg = AdbPairing.readPacket(input, AdbPairing.TYPE_SPAKE2) ?: return@thread
                            val auth = PairingAuth.server(serverCode.toByteArray(Charsets.UTF_8) + FIXED_EXPORTED)
                            auth.initCipher(clientMsg)
                            AdbPairing.writePacket(output, AdbPairing.TYPE_SPAKE2, auth.message)
                            val sealed = AdbPairing.readPacket(input, AdbPairing.TYPE_PEER_INFO) ?: return@thread
                            // 配对码不对:设备端解不开,直接断开,不回包。
                            val plainInfo = try {
                                auth.decrypt(sealed)
                            } catch (e: AEADBadTagException) {
                                return@thread
                            }
                            check(plainInfo.size == AdbPairing.PEER_INFO_SIZE)
                            val info = ByteArray(AdbPairing.PEER_INFO_SIZE)
                            info[0] = AdbPairing.PEER_DEVICE_GUID
                            val guidBytes = guid.toByteArray(Charsets.UTF_8)
                            System.arraycopy(guidBytes, 0, info, 1, guidBytes.size)
                            AdbPairing.writePacket(output, AdbPairing.TYPE_PEER_INFO, auth.encrypt(info))
                        }
                    }
                } catch (e: Throwable) {
                    failure = e
                }
            }
        }

        fun join() {
            worker.join(15_000)
            assertFalse("fake pairing server thread still running", worker.isAlive)
            failure?.let { throw AssertionError("fake pairing server failed", it) }
        }
    }

    /** 会走完 CNXN → STLS → TLS → CNXN 横幅 → OPEN/OKAY/WRTE/CLSE 的假 adbd。 */
    private class FakeAdbd(private val banner: String, private val execOutput: String) {
        private val serverSocket = ServerSocket(0, 1, loopback())
        val port: Int = serverSocket.localPort
        private val serverTls = AdbTls(AdbIdentity.generate("test-adbd"), fixedExporter())
        private lateinit var worker: Thread

        @Volatile
        private var failure: Throwable? = null

        fun start() {
            worker = thread(name = "fake-adbd") {
                try {
                    serverSocket.use { ss ->
                        val plain = ss.accept()
                        plain.soTimeout = 10_000
                        val input = DataInputStream(plain.getInputStream())
                        val output = plain.getOutputStream()
                        val cnxn = AdbMessage.read(input) ?: return@thread
                        check(cnxn.command == AdbMessage.CNXN)
                        output.write(AdbMessage(AdbMessage.STLS, AdbMessage.STLS_VERSION, 0).encode())
                        output.flush()
                        val stls = AdbMessage.read(input) ?: return@thread
                        check(stls.command == AdbMessage.STLS)
                        val tlsSocket = serverTls.wrap(plain, InetSocketAddress("127.0.0.1", port), client = false)
                        tlsSocket.use {
                            val tlsInput = DataInputStream(it.inputStream)
                            val tlsOutput = it.outputStream
                            val bannerBytes = (banner + "\u0000").toByteArray(Charsets.UTF_8)
                            tlsOutput.write(AdbMessage(AdbMessage.CNXN, AdbMessage.VERSION, 4096, bannerBytes).encode())
                            tlsOutput.flush()
                            val open = AdbMessage.read(tlsInput) ?: return@thread
                            check(open.command == AdbMessage.OPEN)
                            val localId = open.arg0
                            val remoteId = 7
                            tlsOutput.write(AdbMessage(AdbMessage.OKAY, remoteId, localId).encode())
                            tlsOutput.flush()
                            tlsOutput.write(
                                AdbMessage(AdbMessage.WRTE, remoteId, localId, execOutput.toByteArray(Charsets.UTF_8)).encode(),
                            )
                            tlsOutput.flush()
                            val ack = AdbMessage.read(tlsInput) ?: return@thread
                            check(ack.command == AdbMessage.OKAY)
                            tlsOutput.write(AdbMessage(AdbMessage.CLSE, remoteId, localId).encode())
                            tlsOutput.flush()
                        }
                    }
                } catch (e: Throwable) {
                    failure = e
                }
            }
        }

        fun join() {
            worker.join(15_000)
            assertFalse("fake adbd thread still running", worker.isAlive)
            failure?.let { throw AssertionError("fake adbd failed", it) }
        }
    }

    /** 只回一个包就断开的假 adbd:用来测握手第一步的错误分类。 */
    private class FakePlainAdbd(private val firstReply: AdbMessage) {
        private val serverSocket = ServerSocket(0, 1, loopback())
        val port: Int = serverSocket.localPort
        private lateinit var worker: Thread

        @Volatile
        private var failure: Throwable? = null

        fun start() {
            worker = thread(name = "fake-plain-adbd") {
                try {
                    serverSocket.use { ss ->
                        val plain = ss.accept()
                        plain.soTimeout = 10_000
                        val input = DataInputStream(plain.getInputStream())
                        AdbMessage.read(input) ?: return@thread
                        plain.getOutputStream().write(firstReply.encode())
                        plain.getOutputStream().flush()
                    }
                } catch (e: Throwable) {
                    failure = e
                }
            }
        }

        fun join() {
            worker.join(15_000)
            assertFalse("fake plain adbd thread still running", worker.isAlive)
            failure?.let { throw AssertionError("fake plain adbd failed", it) }
        }
    }
}
