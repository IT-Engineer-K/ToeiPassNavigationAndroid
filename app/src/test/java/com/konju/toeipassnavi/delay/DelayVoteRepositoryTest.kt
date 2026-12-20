package com.konju.toeipassnavi.delay

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DelayVoteRepositoryTest {

    private class FakeDelayVoteTransport : DelayVoteTransport {
        var getCallCount = 0
        var postCallCount = 0
        var lastGetUrl: String? = null
        var lastPostUrl: String? = null
        var lastPostBody: String? = null

        var nextGetResponse: () -> DelayVoteHttpResponse = {
            DelayVoteHttpResponse(200, """{"lines":{}}""")
        }
        var nextPostResponse: () -> DelayVoteHttpResponse = {
            DelayVoteHttpResponse(200, """{"ok":true,"cooldownSeconds":1800}""")
        }

        override suspend fun getDelayStatus(url: String): DelayVoteHttpResponse {
            getCallCount++
            lastGetUrl = url
            return nextGetResponse()
        }

        override suspend fun postDelayVote(url: String, jsonBody: String): DelayVoteHttpResponse {
            postCallCount++
            lastPostUrl = url
            lastPostBody = jsonBody
            return nextPostResponse()
        }
    }

    @Test
    fun unconfiguredUrlNeverMakesNetworkCallsAndFallsBackSafely() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val transport = FakeDelayVoteTransport()
        val repo = DelayVoteRepository(
            rawApiBaseUrl = "",
            storage = InMemoryDelayVoteStorage(),
            transport = transport,
            ioDispatcher = dispatcher
        )

        assertFalse(repo.isConfigured)
        val snapshot = repo.fetchDelayStatus()
        assertFalse(snapshot.configured)
        assertTrue(snapshot.lines.isEmpty())
        assertNull(repo.getDelayInfo("TOEI_OEDO"))
        assertEquals(0, repo.getCooldownRemainingMinutes("TOEI_OEDO"))

        val voteResult = repo.submitVote("TOEI_OEDO", DelayVoteStatus.DELAY)
        assertEquals(DelayVoteSubmitResult.Error("not_configured"), voteResult)
        assertEquals(0, transport.getCallCount)
        assertEquals(0, transport.postCallCount)
    }

    @Test
    fun insecureNonLocalHttpUrlIsRejected() {
        assertEquals("", DelayVoteCodec.sanitizeApiBaseUrl("http://example.com"))
        assertEquals("https://vote.example.com", DelayVoteCodec.sanitizeApiBaseUrl("https://vote.example.com/"))
        assertEquals("http://localhost:8787", DelayVoteCodec.sanitizeApiBaseUrl("http://localhost:8787/"))
        assertEquals("http://127.0.0.1:8787", DelayVoteCodec.sanitizeApiBaseUrl("http://127.0.0.1:8787/"))
    }

    @Test
    fun fetchDelayStatusUsesFourMinuteCacheAndFiltersThreshold() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var nowMs = 1_000_000L
        val storage = InMemoryDelayVoteStorage()
        val transport = FakeDelayVoteTransport().apply {
            nextGetResponse = {
                DelayVoteHttpResponse(
                    200,
                    """
                    {
                      "lines": {
                        "TOEI_OEDO": {"delay": 5, "normal": 1},
                        "JR_YAMANOTE": {"delay": 2, "normal": 0},
                        "METRO_GINZA": {"delay": 4, "normal": 4},
                        "TRANSFER_WALK_LINE": {"delay": 10, "normal": 0}
                      }
                    }
                    """.trimIndent()
                )
            }
        }
        val repo = DelayVoteRepository(
            rawApiBaseUrl = "https://delay-vote.example.workers.dev/",
            storage = storage,
            transport = transport,
            ioDispatcher = dispatcher,
            clockMs = { nowMs }
        )

        assertTrue(repo.isConfigured)

        // 初回取得: ネットワーク経由 + delay>=3 かつ delay>normal のみ残る
        val first = repo.fetchDelayStatus()
        assertTrue(first.configured)
        assertFalse(first.fromCache)
        assertEquals(1, transport.getCallCount)
        assertEquals("https://delay-vote.example.workers.dev/api/v1/delay-status", transport.lastGetUrl)
        assertEquals(setOf("TOEI_OEDO"), first.lines.keys)
        assertEquals(DelayLineInfo(delay = 5, normal = 1), repo.getDelayInfo("TOEI_OEDO"))
        assertNull(repo.getDelayInfo("JR_YAMANOTE"))
        assertNull(repo.getDelayInfo("METRO_GINZA"))
        assertNull(repo.getDelayInfo("TRANSFER_WALK_LINE"))

        // 3分後: 4分キャッシュヒットで通信しない
        nowMs += 3 * 60 * 1000L
        val cached = repo.fetchDelayStatus()
        assertTrue(cached.fromCache)
        assertEquals(1, transport.getCallCount)
        assertEquals(DelayLineInfo(delay = 5, normal = 1), cached.lines["TOEI_OEDO"])

        // 4分経過後: 再取得される
        nowMs += 60 * 1000L
        transport.nextGetResponse = {
            DelayVoteHttpResponse(200, """{"lines":{"TOEI_ASAKUSA":{"delay":3,"normal":1}}}""")
        }
        val refreshed = repo.fetchDelayStatus()
        assertFalse(refreshed.fromCache)
        assertEquals(2, transport.getCallCount)
        assertEquals(setOf("TOEI_ASAKUSA"), refreshed.lines.keys)
    }

    @Test
    fun fetchDelayStatusFallsBackToStaleCacheOnNetworkError() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var nowMs = 10_000L
        val storage = InMemoryDelayVoteStorage(
            statusCache = CachedDelayStatus(
                fetchedAtMs = 1_000L,
                lines = mapOf("TOEI_MITA" to DelayLineInfo(delay = 4, normal = 0))
            )
        )
        nowMs += 5 * 60 * 1000L
        val transport = FakeDelayVoteTransport().apply {
            nextGetResponse = { throw IOException("timeout") }
        }
        val repo = DelayVoteRepository(
            rawApiBaseUrl = "https://delay-vote.example.workers.dev",
            storage = storage,
            transport = transport,
            ioDispatcher = dispatcher,
            clockMs = { nowMs }
        )

        val snapshot = repo.fetchDelayStatus()
        assertTrue(snapshot.configured)
        assertTrue(snapshot.fromCache)
        assertEquals("timeout", snapshot.error)
        assertEquals(DelayLineInfo(delay = 4, normal = 0), snapshot.lines["TOEI_MITA"])
    }

    @Test
    fun submitVoteEnforcesThirtyMinutePerLineCooldown() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var nowMs = 5_000_000L
        val transport = FakeDelayVoteTransport()
        val repo = DelayVoteRepository(
            rawApiBaseUrl = "https://delay-vote.example.workers.dev",
            storage = InMemoryDelayVoteStorage(),
            transport = transport,
            ioDispatcher = dispatcher,
            clockMs = { nowMs }
        )

        // 初回投票は成功し、30分クールダウンが記録される
        val first = repo.submitVote("TOEI_OEDO", DelayVoteStatus.DELAY)
        assertEquals(DelayVoteSubmitResult.Success("TOEI_OEDO", DelayVoteStatus.DELAY, 30), first)
        assertEquals(1, transport.postCallCount)
        assertEquals(30, repo.getCooldownRemainingMinutes("TOEI_OEDO"))

        // 10分後の同一路線再投票はローカルクールダウンでブロックされ通信しない
        nowMs += 10 * 60 * 1000L
        val blocked = repo.submitVote("TOEI_OEDO", DelayVoteStatus.NORMAL)
        assertEquals(DelayVoteSubmitResult.RateLimited(20), blocked)
        assertEquals(1, transport.postCallCount)

        // 別路線は投票可能
        val otherLine = repo.submitVote("TOEI_SHINJUKU", DelayVoteStatus.NORMAL)
        assertEquals(DelayVoteSubmitResult.Success("TOEI_SHINJUKU", DelayVoteStatus.NORMAL, 30), otherLine)
        assertEquals(2, transport.postCallCount)

        // 30分経過後は再び同一路線に投票できる
        nowMs += 20 * 60 * 1000L
        assertEquals(0, repo.getCooldownRemainingMinutes("TOEI_OEDO"))
        val afterCooldown = repo.submitVote("TOEI_OEDO", DelayVoteStatus.NORMAL)
        assertEquals(DelayVoteSubmitResult.Success("TOEI_OEDO", DelayVoteStatus.NORMAL, 30), afterCooldown)
        assertEquals(3, transport.postCallCount)
    }

    @Test
    fun submitVoteRecordsCooldownWhenServerReturns429() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val transport = FakeDelayVoteTransport().apply {
            nextPostResponse = {
                DelayVoteHttpResponse(429, """{"ok":false,"error":"rate_limited","retryAfterSeconds":1200}""")
            }
        }
        val repo = DelayVoteRepository(
            rawApiBaseUrl = "https://delay-vote.example.workers.dev",
            storage = InMemoryDelayVoteStorage(),
            transport = transport,
            ioDispatcher = dispatcher,
            clockMs = { 100_000L }
        )

        val result = repo.submitVote("JR_CHUO", DelayVoteStatus.DELAY)
        assertEquals(DelayVoteSubmitResult.RateLimited(20), result)
        assertEquals(20, repo.getCooldownRemainingMinutes("JR_CHUO"))
    }

    @Test
    fun delayVoteAllowlistMatchesKanto122LinesOnly() {
        assertEquals(122, DelayVoteCodec.ALLOWED_LINE_IDS.size)
        assertTrue(DelayVoteCodec.isLineSupported("TOEI_OEDO"))
        assertTrue(DelayVoteCodec.isLineSupported("JR_CHUO"))
        assertTrue(DelayVoteCodec.isLineSupported("METRO_GINZA"))
        assertFalse(DelayVoteCodec.isLineSupported("JR_HOKURIKUSHINKANSEN"))
        assertFalse(DelayVoteCodec.isLineSupported("OKINAWA_MONORAIL_OKINAWATOSHIMONORERUSEN"))
        assertFalse(DelayVoteCodec.isLineSupported("TRANSFER_WALK_LINE"))
        assertFalse(DelayVoteCodec.isLineSupported(""))
    }
}
