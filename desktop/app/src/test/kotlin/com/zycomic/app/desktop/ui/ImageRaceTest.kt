package com.zycomic.app.desktop.ui

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 图源竞速与域名健康度：首选域名慢/坏时不能一直干等，
 * 失败过的域名要退到候选末尾，最近打赢的域名下次排第一。
 */
class ImageRaceTest {

    private val manwaPool = listOf("mwfimsvfast18.cc", "mwfimsvfast40.cc", "newmwtuyuan1.cc")

    @After
    fun tearDown() {
        ImageHostGroups.update(emptyList())
        ImageHostHealth.reset()
        ImageHostHealth.failureThreshold = 2
        ImageHostHealth.cooldownMs = 60_000L
    }

    @Test
    fun `首选很快失败时立刻换下一个`() = runBlocking {
        val tried = mutableListOf<String>()
        val bytes = raceCandidates(listOf("a", "b", "c"), staggerMs = 5_000L) { candidate ->
            tried += candidate
            if (candidate == "a") null else byteArrayOf(2)
        }
        assertContentEquals(byteArrayOf(2), bytes)
        assertEquals(listOf("a", "b"), tried, "失败后要立刻补下一个，不能等 stagger")
    }

    @Test
    fun `首选很慢时并行追加候选，谁先回来用谁`() = runBlocking {
        val slowCancelled = AtomicInteger()
        val bytes = raceCandidates(listOf("slow", "fast"), staggerMs = 80L) { candidate ->
            if (candidate == "slow") {
                try {
                    delay(3_000)
                    byteArrayOf(1)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    slowCancelled.incrementAndGet()
                    throw e
                }
            } else {
                byteArrayOf(2)
            }
        }
        assertContentEquals(byteArrayOf(2), bytes)
        delay(100)
        assertEquals(1, slowCancelled.get(), "胜出后慢的那个要被取消")
    }

    @Test
    fun `候选全部失败返回 null`() = runBlocking {
        val tried = AtomicInteger()
        val bytes = raceCandidates(listOf("a", "b"), staggerMs = 50L) {
            tried.incrementAndGet()
            null
        }
        assertNull(bytes)
        assertEquals(2, tried.get())
    }

    @Test
    fun `连续失败达到阈值后进入冷却，冷却期内排到候选末尾`() {
        ImageHostGroups.update(listOf(manwaPool, emptyList(), emptyList()))
        ImageHostHealth.reportFailure("mwfimsvfast18.cc")
        assertFalse(ImageHostHealth.isCooling("mwfimsvfast18.cc"), "只失败一次还不冷却")
        ImageHostHealth.reportFailure("mwfimsvfast18.cc")
        assertTrue(ImageHostHealth.isCooling("mwfimsvfast18.cc"))

        val candidates = listOf("https://mwfimsvfast18.cc/a.jpg", "https://mwfimsvfast40.cc/a.jpg")
        assertEquals(
            listOf("https://mwfimsvfast40.cc/a.jpg", "https://mwfimsvfast18.cc/a.jpg"),
            ImageHostHealth.order(candidates),
        )
        // 冷却结束（传一个很晚的时间）后恢复原顺序
        assertEquals(candidates, ImageHostHealth.order(candidates, System.currentTimeMillis() + 120_000))
    }

    @Test
    fun `竞速胜出的域名下次排第一`() {
        ImageHostGroups.update(listOf(manwaPool, emptyList(), emptyList()))
        ImageHostHealth.reportSuccess("newmwtuyuan1.cc")

        val candidates = listOf("https://mwfimsvfast18.cc/a.jpg", "https://newmwtuyuan1.cc/a.jpg")
        assertEquals(
            listOf("https://newmwtuyuan1.cc/a.jpg", "https://mwfimsvfast18.cc/a.jpg"),
            ImageHostHealth.order(candidates),
        )
    }

    @Test
    fun `成功一次会清掉失败计数`() {
        ImageHostHealth.reportFailure("mwfimsvfast18.cc")
        ImageHostHealth.reportSuccess("mwfimsvfast18.cc")
        ImageHostHealth.reportFailure("mwfimsvfast18.cc")
        assertFalse(ImageHostHealth.isCooling("mwfimsvfast18.cc"), "失败计数被重置后不该累计到阈值")
    }
}
