package app.nestro.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** 第14轮项7 MCP 简易版断言：保存→持久化重读、旧配置迁移、连接状态流转、失败原因人话。 */
class McpSimpleConnectTest {

 private class FakeKv : McpKeyValueStore {
  val map = mutableMapOf<String, String>()
  override fun getString(key: String): String? = map[key]
  override fun contains(key: String): Boolean = map.containsKey(key)
  override fun putString(key: String, value: String): Boolean {
   map[key] = value
   return true
  }
  override fun putStringAndTimestamp(key: String, value: String, tsKey: String, tsValue: Long): Boolean {
   map[key] = value
   map[tsKey] = tsValue.toString()
   return true
  }
 }

 @Test fun saveNameAndAddressPersistsAndRereadsIdentically() {
  val kv = FakeKv()
  val store = McpToolCenterStore(kv)
  val server = McpServerRecord("srv-1", "文档助手", "https://example.com/mcp", enabled = false)
  store.saveServer(server)
  // 新建 store 模拟重启后重读持久化
  val reread = McpToolCenterStore(kv).listServers()
  assertEquals(listOf(server), reread)
  store.setServerEnabled("srv-1", true)
  assertEquals(true, McpToolCenterStore(kv).findServer("srv-1")?.enabled)
 }

 @Test fun toolGrantPersistsAndDisabledServerBlocksGrant() {
  val kv = FakeKv()
  val store = McpToolCenterStore(kv)
  store.saveServer(McpServerRecord("srv-1", "Docs", "https://example.com/mcp", enabled = true))
  val tool = McpToolDescriptor("mcp_x", "srv-1", "Docs", "search", "", "{}", true, granted = false)
  store.replaceServerTools("srv-1", listOf(tool))
  assertEquals(false, McpToolCenterStore(kv).isToolGranted("mcp_x"))
  store.setToolGranted("mcp_x", true)
  assertEquals(true, McpToolCenterStore(kv).isToolGranted("mcp_x"))
  store.setServerEnabled("srv-1", false)
  assertEquals(false, McpToolCenterStore(kv).isToolGranted("mcp_x"))
 }

 @Test fun legacyServerJsonWithUrlFieldAndMissingNameStillDecodes() {
  val legacy = """[{"id":"old-1","url":"https://example.com/mcp"}]"""
  val decoded = McpToolCenterCodec.decodeServersOrNull(legacy)
  assertEquals(1, decoded?.size)
  assertEquals("https://example.com/mcp", decoded?.single()?.endpoint)
  assertEquals("https://example.com/mcp", decoded?.single()?.name)
  assertEquals(true, decoded?.single()?.enabled)
 }

 @Test fun connectionStateTransitionsCoverConnectingFailureAndSuccess() {
  val server = McpServerRecord("srv-1", "Docs", "https://example.com/mcp", enabled = false)
  var states = McpConnectionStateMachine.initialStates(listOf(server), emptyList())
  assertEquals(McpConnectionStatus.DISCONNECTED, states.getValue("srv-1").status)

  states = McpConnectionStateMachine.onConnecting(states, "srv-1")
  assertEquals(McpConnectionStatus.CONNECTING, states.getValue("srv-1").status)
  assertEquals("连接中…", states.getValue("srv-1").displayText())

  states = McpConnectionStateMachine.onFailed(states, "srv-1", "连接超时，请检查网络或确认服务是否在线")
  assertEquals(McpConnectionStatus.FAILED, states.getValue("srv-1").status)
  assertTrue(states.getValue("srv-1").displayText().contains("连接超时"))

  states = McpConnectionStateMachine.onConnecting(states, "srv-1")
  assertEquals("", states.getValue("srv-1").failureReason)
  states = McpConnectionStateMachine.onConnected(states, "srv-1", toolCount = 3)
  assertEquals(McpConnectionStatus.CONNECTED, states.getValue("srv-1").status)
  assertEquals("已连接（3 个工具）", states.getValue("srv-1").displayText())

  states = McpConnectionStateMachine.onDisconnected(states, "srv-1")
  assertEquals(McpConnectionStatus.DISCONNECTED, states.getValue("srv-1").status)
 }

 @Test fun enabledButNeverVerifiedServerIsNotShownAsConnected() {
  val enabledNoTools = McpServerRecord("srv-1", "Docs", "https://example.com/mcp", enabled = true)
  val states = McpConnectionStateMachine.initialStates(listOf(enabledNoTools), emptyList())
  assertEquals(McpConnectionStatus.DISCONNECTED, states.getValue("srv-1").status)

  val tool = McpToolDescriptor("mcp_x", "srv-1", "Docs", "search", "", "{}", true, granted = false)
  val verified = McpConnectionStateMachine.initialStates(listOf(enabledNoTools), listOf(tool))
  assertEquals(McpConnectionStatus.CONNECTED, verified.getValue("srv-1").status)
  assertEquals(1, verified.getValue("srv-1").toolCount)
 }

 @Test fun failureReasonsMapToHumanLanguage() {
  assertTrue(McpErrorMapper.humanize(UnknownHostException("example.com")).contains("地址不对"))
  assertTrue(McpErrorMapper.humanize(SocketTimeoutException("timeout")).contains("超时"))
  assertTrue(McpErrorMapper.humanize(ConnectException("Connection refused")).contains("拒绝连接"))
  assertTrue(McpErrorMapper.humanizeMessage("MCP HTTP 401：unauthorized").contains("拒绝访问"))
  assertTrue(McpErrorMapper.humanizeMessage("MCP HTTP 404：not found").contains("地址不对"))
  assertTrue(McpErrorMapper.humanizeMessage("MCP HTTP 503：busy").contains("服务端暂时异常"))
  assertTrue(McpErrorMapper.humanizeMessage("MCP initialize 失败（-32601）：Method not found").contains("协议不兼容"))
  assertTrue(McpErrorMapper.humanizeMessage("仅允许有效的 HTTPS 远程 MCP 地址").contains("地址不对"))
  // 纯英文技术报错不原样甩给用户
  assertEquals("连接失败，请检查地址与服务状态后重试", McpErrorMapper.humanizeMessage("java.lang.IllegalStateException: boom"))
  assertEquals("连接失败，请检查地址后重试", McpErrorMapper.humanizeMessage(null))
 }
}
