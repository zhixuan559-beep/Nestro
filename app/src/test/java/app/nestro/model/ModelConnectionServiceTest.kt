package app.nestro.model

import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第八轮第 2 项：测试失败只说人话——结果文案里不许出现原始错误码、HTTP 状态码与异常原文。
 */
class ModelConnectionServiceTest {

    private val forbiddenFragments = listOf(
        "HTTP", "401", "403", "404", "429", "500", "502", "503", "504",
        "UnknownHost", "SocketTimeout", "IllegalStateException"
    )

    private fun assertHumanReadable(result: String) {
        assertTrue("结果不能为空", result.isNotBlank())
        forbiddenFragments.forEach { fragment ->
            assertFalse("人话结果里不许出现原始错误码/异常名：$fragment（结果：$result）", result.contains(fragment))
        }
    }

    @Test
    fun httpStatusMapsToHumanReadableReasons() {
        assertEquals("连接成功", ModelConnectionService.humanizeHttpStatus(200))
        assertEquals("连接成功", ModelConnectionService.humanizeHttpStatus(204))
        assertEquals("Key 不对或已过期，请检查后重新填写", ModelConnectionService.humanizeHttpStatus(401))
        assertEquals("Key 不对或已过期，请检查后重新填写", ModelConnectionService.humanizeHttpStatus(403))
        assertEquals("服务地址不对或该功能还没开通，请检查配置", ModelConnectionService.humanizeHttpStatus(404))
        assertEquals("服务商那边太忙或额度用完了，稍后再试", ModelConnectionService.humanizeHttpStatus(429))
        assertEquals("服务商那边出了点问题，稍后再试", ModelConnectionService.humanizeHttpStatus(500))
        assertEquals("服务商那边出了点问题，稍后再试", ModelConnectionService.humanizeHttpStatus(503))
        // 418 是 4xx 客户端错误，走「请求不对」；真正未映射的状态码（如 302）才落到通用兜底。
        assertEquals("请求不对，请检查配置后重试", ModelConnectionService.humanizeHttpStatus(418))
        assertEquals("暂时连不上，请检查 Key 和网络后重试", ModelConnectionService.humanizeHttpStatus(302))
    }

    @Test
    fun httpStatusResultsContainNoRawCodes() {
        listOf(200, 400, 401, 403, 404, 429, 500, 502, 503, 999).forEach { status ->
            assertHumanReadable(ModelConnectionService.humanizeHttpStatus(status))
        }
    }

    @Test
    fun authFailuresBecomeKeyGuidance() {
        assertEquals(
            "Key 不对或已过期，请检查后重新填写",
            ModelConnectionService.humanizeTestError(IllegalStateException("HTTP 401: Incorrect API key provided"))
        )
        assertEquals(
            "Key 不对或已过期，请检查后重新填写",
            ModelConnectionService.humanizeTestError(IllegalStateException("HTTP 403: authentication failed"))
        )
    }

    @Test
    fun networkFailuresBecomeNetworkGuidance() {
        assertEquals(
            "网络不通，请检查手机网络后重试",
            ModelConnectionService.humanizeTestError(UnknownHostException("api.deepseek.com"))
        )
        assertEquals(
            "网络不通，请检查手机网络后重试",
            ModelConnectionService.humanizeTestError(IllegalStateException("Unable to resolve host \"api.openai.com\""))
        )
        assertEquals(
            "连接超时，可能是网络不通，请稍后再试",
            ModelConnectionService.humanizeTestError(SocketTimeoutException("Read timed out"))
        )
    }

    @Test
    fun providerFailuresBecomeProviderGuidance() {
        assertEquals(
            "服务商那边出了点问题，稍后再试",
            ModelConnectionService.humanizeTestError(IllegalStateException("HTTP 500: Internal Server Error"))
        )
        assertEquals(
            "服务商那边太忙或额度用完了，稍后再试",
            ModelConnectionService.humanizeTestError(IllegalStateException("HTTP 429: rate limit exceeded"))
        )
        assertEquals(
            "模型名称不对或该模型还没开通，请换一个模型试试",
            ModelConnectionService.humanizeTestError(IllegalStateException("HTTP 404: model not found"))
        )
    }

    @Test
    fun unknownFailuresFallBackToGenericGuidanceWithoutRawText() {
        val result = ModelConnectionService.humanizeTestError(
            IllegalStateException("Something odd happened at 2026-12-06T04:00:00Z")
        )
        assertEquals("暂时连不上，请检查 Key 和网络后重试", result)
        assertHumanReadable(result)
    }

    @Test
    fun allHumanizedErrorsContainNoRawCodesOrExceptionText() {
        val errors = listOf(
            IllegalStateException("HTTP 401: Incorrect API key provided"),
            IllegalStateException("HTTP 403 Forbidden"),
            IllegalStateException("HTTP 404: model does not exist"),
            IllegalStateException("HTTP 429 Too Many Requests"),
            IllegalStateException("HTTP 500 Internal Server Error"),
            IllegalStateException("HTTP 502 Bad Gateway"),
            UnknownHostException("api.deepseek.com"),
            SocketTimeoutException("connect timed out"),
            IllegalStateException("Connection refused"),
            RuntimeException("boom")
        )
        errors.forEach { assertHumanReadable(ModelConnectionService.humanizeTestError(it)) }
    }
}
