package app.nestro.model

import app.nestro.data.ChatMessage
import app.nestro.data.ModelConfig
import app.nestro.data.OpenAiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.UUID

/** Application-level model connectivity check shared by model-management UI. */
class ModelConnectionService {
    internal suspend fun test(candidate: ModelConfig): String {
        require(candidate.baseUrl.startsWith("https://") && candidate.model.isNotBlank() && candidate.apiKey.isNotBlank()) {
            "请填写 HTTPS 地址、模型名称和 API Key"
        }
        val response = withContext(Dispatchers.IO) {
            OpenAiClient.complete(
                candidate,
                listOf(ChatMessage(UUID.randomUUID().toString(), "user", "Reply with OK.")),
                ""
            )
        }
        return if (response.isBlank()) "连接成功，但模型返回了空内容。" else "连接成功：模型已返回内容。"
    }

    /**
     * 第八轮第 2 项：带人话结果的语言模型测试。成功返回「连接成功…」；
     * 失败只说人话原因，绝不把原始异常、HTTP 状态码、错误码原文带给用户。
     */
    internal suspend fun testHumanized(candidate: ModelConfig): String {
        return runCatching { test(candidate) }.fold(
            onSuccess = { it },
            onFailure = { humanizeTestError(it) }
        )
    }

    /**
     * 第八轮第 2 项：通用只读探针——对预置地址发一次最小 GET 请求，
     * 只验「服务通不通、Key 对不对」，不创建任何任务、不花钱、不发真实业务请求。
     * 用途：语音预置 GET {baseUrl}/models；视频 Ark GET {baseUrl}/models（Ark 没有任务列表接口）；
     * 视频百炼 GET api/v1/deployments/models 列表。
     * 成功（2xx）返回「连接成功」；其余一律返回人话原因，不带原始错误码。
     */
    internal suspend fun testEndpoint(
        baseUrl: String,
        apiKey: String,
        path: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): String {
        if (!baseUrl.startsWith("https://", ignoreCase = true) || apiKey.isBlank()) {
            return "请先填写 API Key"
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                val endpoint = baseUrl.trim().trimEnd('/') + "/" + path.trim().trimStart('/')
                val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("Authorization", "Bearer $apiKey")
                    extraHeaders.forEach { (name, value) -> setRequestProperty(name, value) }
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    val status = connection.responseCode
                    // 读掉响应体再断开，避免连接复用时残留数据。
                    runCatching { connection.inputStream?.use { it.readBytes() } }
                    runCatching { connection.errorStream?.use { it.readBytes() } }
                    humanizeHttpStatus(status)
                } finally {
                    connection.disconnect()
                }
            }.fold(
                onSuccess = { it },
                onFailure = { humanizeTestError(it) }
            )
        }
    }

    companion object {
        /**
         * 第八轮第 2 项：测试失败只说人话。按异常类型与状态码分类，
         * 返回文案里不含任何原始错误码、状态码与异常原文（纯函数，可单测）。
         */
        fun humanizeTestError(error: Throwable): String {
            // 先按异常类型分类：UnknownHostException 的 message 只是主机名
            // （如 "api.deepseek.com"），只看文案认不出是网络问题，必须看类型。
            var cursor: Throwable? = error
            while (cursor != null) {
                when (cursor) {
                    is UnknownHostException, is ConnectException ->
                        return "网络不通，请检查手机网络后重试"
                    is SocketTimeoutException ->
                        return "连接超时，可能是网络不通，请稍后再试"
                }
                cursor = cursor.cause
            }
            val message = buildString {
                var node: Throwable? = error
                while (node != null) {
                    append(node.message ?: "")
                    append(' ')
                    node = node.cause
                }
            }
            return humanizeTestMessage(message)
        }

        /** 按 HTTP 状态码给人话原因（纯函数，可单测）。 */
        fun humanizeHttpStatus(status: Int): String = when {
            status in 200..299 -> "连接成功"
            status == 401 || status == 403 -> "Key 不对或已过期，请检查后重新填写"
            status == 404 -> "服务地址不对或该功能还没开通，请检查配置"
            status == 429 -> "服务商那边太忙或额度用完了，稍后再试"
            status in 400..499 -> "请求不对，请检查配置后重试"
            status in 500..599 -> "服务商那边出了点问题，稍后再试"
            else -> "暂时连不上，请检查 Key 和网络后重试"
        }

        internal fun humanizeTestMessage(message: String): String {
            val lower = message.lowercase()
            return when {
                lower.contains("401") || lower.contains("403") ||
                    lower.contains("unauthorized") || lower.contains("invalid api key") ||
                    lower.contains("incorrect api key") || lower.contains("authentication") ||
                    lower.contains("api key") && lower.contains("invalid") -> "Key 不对或已过期，请检查后重新填写"
                lower.contains("unknownhost") || lower.contains("unable to resolve host") ||
                    lower.contains("failed to connect") || lower.contains("connectexception") ||
                    lower.contains("network is unreachable") || lower.contains("eai_nodata") ||
                    lower.contains("no route to host") -> "网络不通，请检查手机网络后重试"
                lower.contains("sockettimeout") || lower.contains("timeout") ||
                    lower.contains("timed out") -> "连接超时，可能是网络不通，请稍后再试"
                lower.contains("429") || lower.contains("rate limit") ||
                    lower.contains("quota") || lower.contains("insufficient_quota") ||
                    lower.contains("额度") -> "服务商那边太忙或额度用完了，稍后再试"
                lower.contains("500") || lower.contains("502") || lower.contains("503") ||
                    lower.contains("504") || lower.contains("internal server error") ||
                    lower.contains("bad gateway") || lower.contains("service unavailable") ||
                    lower.contains("server error") -> "服务商那边出了点问题，稍后再试"
                lower.contains("404") || lower.contains("not found") ||
                    lower.contains("model not found") || lower.contains("does not exist") ->
                    "模型名称不对或该模型还没开通，请换一个模型试试"
                lower.contains("ssl") || lower.contains("certificate") ->
                    "连接被中断了，可能是网络或时间不对，请稍后再试"
                else -> "暂时连不上，请检查 Key 和网络后重试"
            }
        }
    }
}
