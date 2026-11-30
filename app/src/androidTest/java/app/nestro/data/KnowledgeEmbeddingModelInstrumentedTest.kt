package app.nestro.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.net.ConnectException
import java.net.UnknownHostException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.sqrt

@RunWith(AndroidJUnit4::class)
class KnowledgeEmbeddingModelInstrumentedTest {
    @Test fun downloadsAndRunsChineseEmbeddingModelLocally() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // 该测试每次在全新模拟器里现从 huggingface.co 下载模型：模拟器 DNS/网络一抖
        // 就会以 UnknownHostException 失败（#1912），与代码无关。网络不可达时跳过，
        // 不让偶发断网拖垮整轮 instrumented；HTTP 错误、损坏下载、向量断言仍如实失败。
        try {
            KnowledgeEmbeddingModelManager.install(context)
        } catch (e: UnknownHostException) {
            Assume.assumeTrue("跳过：模拟器无法解析 huggingface.co（网络不可达），非代码问题", false)
        } catch (e: ConnectException) {
            Assume.assumeTrue("跳过：模拟器无法连接 huggingface.co（网络不可达），非代码问题", false)
        }
        assertTrue(KnowledgeEmbeddingModelManager.isInstalled(context))

        val vectors = KnowledgeEmbeddingModelManager.embed(
            context,
            listOf(
                "如何提高中文文档检索的准确率",
                "怎样让中文资料搜索结果更加精准",
                "今天足球比赛的比分和天气预报"
            )
        )
        assertEquals(3, vectors.size)
        assertTrue(vectors.all { it.size == 512 && it.all { value -> value.isFinite() } })
        val relatedSimilarity = cosine(vectors[0], vectors[1])
        val unrelatedSimilarity = cosine(vectors[0], vectors[2])
        assertTrue(
            "中文语义近义问题应比无关主题更相似：related=$relatedSimilarity unrelated=$unrelatedSimilarity",
            relatedSimilarity > unrelatedSimilarity
        )
    }

    private fun cosine(left: FloatArray, right: FloatArray): Double {
        val dot = left.indices.sumOf { left[it].toDouble() * right[it].toDouble() }
        val leftNorm = sqrt(left.sumOf { it.toDouble() * it.toDouble() })
        val rightNorm = sqrt(right.sumOf { it.toDouble() * it.toDouble() })
        return dot / (leftNorm * rightNorm)
    }
}
