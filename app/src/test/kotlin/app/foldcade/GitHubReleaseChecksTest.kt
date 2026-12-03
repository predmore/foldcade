package app.foldcade

import app.foldcade.net.PublicResponse
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class GitHubReleaseChecksTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun responseAndEtagSurviveRestartsAndRevalidateAtExpiry() = runTest {
        val directory = temp.newFolder()
        var now = 100_000L
        fun start() = GitHubReleaseChecks(directory, backgroundScope, elapsed = { 0L }, wallTime = { now })

        val first = start().get("first") { headers ->
            assertNull(headers["If-None-Match"])
            response(200, "ETag" to "release-tag")
        }

        val afterRestart = start()
        now += GitHubReleaseChecks.FRESH_MS - 1
        val fresh = afterRestart.get("first") { error("Fresh response should be reused") }
        assertEquals(200, fresh.status)
        assertArrayEquals(first.body, fresh.body)

        now++
        val revalidated = afterRestart.get("first") { headers ->
            assertEquals("release-tag", headers["If-None-Match"])
            response(304, "ETag" to "renewed-tag")
        }
        assertEquals(200, revalidated.status)
        assertArrayEquals(first.body, revalidated.body)
        val afterRevalidation = start()
        assertArrayEquals(first.body, afterRevalidation.get("first") { error("304 should renew freshness") }.body)
        assertEquals(200, afterRevalidation.get("first", revalidate = true) { headers ->
            assertEquals("renewed-tag", headers["If-None-Match"])
            response(304)
        }.status)
    }

    @Test
    fun explicitCheckRevalidatesEvenWhenBrowsingWouldUseCachedResponse() = runTest {
        var elapsed = 0L
        val checks = GitHubReleaseChecks(temp.newFolder(), backgroundScope, { elapsed }, { 0L }, wait = { elapsed += it })
        checks.get("first") { response(200, "ETag" to "old-tag") }
        checks.get("first", revalidate = true) { headers ->
            assertEquals("old-tag", headers["If-None-Match"])
            PublicResponse(200, "new payload".encodeToByteArray())
        }
        val updated = checks.get("first") { error("Updated response should be reused") }
        assertEquals("new payload", updated.body.decodeToString())
    }

    @Test
    fun simultaneousChecksShareOneRequestPerEndpointAndAreSpaced() = runTest {
        var elapsed = 0L
        val checks = GitHubReleaseChecks(temp.newFolder(), backgroundScope, { elapsed }, { 0L }, wait = { elapsed += it })
        val requests = mutableListOf<Long>()
        listOf("first", "second", "first").map { key ->
            async {
                checks.get(key) {
                    requests += elapsed
                    response(404)
                }
            }
        }.awaitAll()
        assertEquals(listOf(0L, 300L), requests)
    }

    @Test
    fun startupCanReadTheFirstPageAndScheduledSearchCanFetchTheMissingPage() = runTest {
        val directory = temp.newFolder()
        val initial = GitHubReleaseChecks(directory, backgroundScope, { 0L }, { 0L })
        val fullPage = List(RELEASE_LIST_PAGE_SIZE) { "{}" }.joinToString(",", "[", "]")
        initial.get("page-1") { PublicResponse(200, fullPage.encodeToByteArray()) }

        val restarted = GitHubReleaseChecks(directory, backgroundScope, { 0L }, { 0L })
        val restoredPages = mutableListOf<Int>()
        val restore = runCatching {
            findReleaseInPages(read = { page ->
                restarted.get("page-$page", cacheOnly = true) { error("Startup restore must use disk") }
                    .also { restoredPages += page }.body.decodeToString()
            }, select = { null })
        }
        assertTrue(restore.exceptionOrNull() is GitHubReleaseNotCached)
        assertEquals(listOf(1), restoredPages)

        val older = PluginRelease("older", "https://example.com/release", 1)
        val fetchedPages = mutableListOf<Int>()
        val scheduled = findReleaseInPages(read = { page ->
            restarted.get("page-$page") {
                fetchedPages += page
                PublicResponse(200, "[{}]".encodeToByteArray())
            }.body.decodeToString()
        }) { json -> older.takeUnless { json == fullPage } }
        assertEquals(older, scheduled)
        assertEquals(listOf(2), fetchedPages)
    }

    @Test
    fun installRetryCanSkipARefusedReleaseAndReadAnUncachedOlderPage() = runTest {
        val checks = GitHubReleaseChecks(temp.newFolder(), backgroundScope, { 0L }, { 0L }, wait = {})
        val fullPage = List(RELEASE_LIST_PAGE_SIZE) { "{}" }.joinToString(",", "[", "]")
        val refused = PluginRelease("refused", "https://example.com/refused", 1)
        val older = PluginRelease("older", "https://example.com/older", 1)
        val fetchedPages = mutableListOf<Int>()
        suspend fun read(page: Int) = checks.get("page-$page") {
            fetchedPages += page
            PublicResponse(200, (if (page == 1) fullPage else "[{}]").encodeToByteArray())
        }.body.decodeToString()

        val first = findReleaseInPages(read = ::read) { refused }
        val retry = findReleaseInPages(read = ::read) { json ->
            val candidate = if (json == fullPage) refused else older
            candidate.takeUnless { it == first }
        }
        assertEquals(refused, first)
        assertEquals(older, retry)
        assertEquals(listOf(1, 2), fetchedPages)
    }

    @Test
    fun aFreshCachedPageDoesNotSpendTheNextPagesRequestAllowance() = runTest {
        val checks = GitHubReleaseChecks(temp.newFolder(), backgroundScope, { 0L }, { 0L }, wait = {})
        var requests = 0
        val takeRequest = { requests++ == 0 }
        checks.get("first") { response(200) }

        checks.get("first", takeRequest = takeRequest) { error("Cached page should not need a request") }
        assertEquals(0, requests)
        checks.get("second", takeRequest = takeRequest) { response(200) }
        val failure = runCatching {
            checks.get("third", takeRequest = takeRequest) { error("The allowance was already used") }
        }.exceptionOrNull()
        assertTrue(failure is GitHubReleaseNotCached)
    }

    @Test
    fun aRowThatLeavesDuringPacingDoesNotSendARequest() = runTest {
        var visible = true
        val checks = GitHubReleaseChecks(temp.newFolder(), backgroundScope, { 0L }, { 0L }, wait = {
            visible = false
        })
        checks.get("first") { response(200) }

        val skipped = runCatching {
            checks.get("scrolled-away", canSend = { visible }) { error("The row left before the request was ready") }
        }
        assertTrue(skipped.exceptionOrNull() is GitHubReleaseNotCached)
    }

    @Test
    fun cancelledBrowseCheckDoesNotSendItsQueuedRequest() = runTest {
        val waitingForSpacing = CompletableDeferred<Unit>()
        val spacingComplete = CompletableDeferred<Unit>()
        val checks = GitHubReleaseChecks(temp.newFolder(), backgroundScope, { 0L }, { 0L }, wait = {
            waitingForSpacing.complete(Unit)
            spacingComplete.await()
        })
        checks.get("first") { response(200) }

        val browsing = async {
            checks.get("scrolled-away") { error("A cancelled browse must never send a request") }
        }
        waitingForSpacing.await()
        browsing.cancelAndJoin()

        spacingComplete.complete(Unit)
        assertEquals(200, checks.get("still-visible") { response(200) }.status)
    }

    @Test
    fun exhausted403And429SharePauseAcrossEndpointsAndRestarts() = runTest {
        for (status in listOf(403, 429)) {
            val directory = temp.newFolder()
            var now = 100_000L
            fun start() = GitHubReleaseChecks(directory, backgroundScope, { now }, { now })
            val checks = start()
            checks.get("first") { response(200, "ETag" to "release-tag") }

            now += GitHubReleaseChecks.FRESH_MS
            val reset = now + 42_000L
            val stale = checks.get("first") { headers ->
                assertEquals("release-tag", headers["If-None-Match"])
                response(status, "X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to (reset / 1000).toString())
            }
            assertEquals(200, stale.status)
            assertEquals("payload", stale.body.decodeToString())
            assertEquals(reset, checks.pausedUntil.value)

            val restarted = start()
            for (cacheOnly in listOf(false, true)) {
                val cached = restarted.get("first", revalidate = true, cacheOnly = cacheOnly) {
                    error("Rate limit should pause revalidation")
                }
                assertEquals(200, cached.status)
                val failure = runCatching {
                    restarted.get("second", revalidate = true, cacheOnly = cacheOnly) {
                        error("Rate limit should pause other endpoints")
                    }
                }.exceptionOrNull() as GitHubChecksPaused
                assertEquals(reset, failure.untilMillis)
            }
            assertEquals(reset, restarted.pausedUntil.value)

            now = reset
            assertEquals(200, restarted.get("first") { headers ->
                assertEquals("release-tag", headers["If-None-Match"])
                response(304)
            }.status)
            assertEquals(0L, restarted.pausedUntil.value)
            val afterReset = start()
            assertEquals(200, afterReset.get("first", cacheOnly = true) { error("Response should still be cached") }.status)
            assertEquals(0L, afterReset.pausedUntil.value)
        }
    }

    @Test
    fun restoredPauseClearsAtExactResetWithoutAnotherRequest() = runBlocking {
        val directory = temp.newFolder()
        val scheduler = TestCoroutineScheduler()
        val scope = CoroutineScope(StandardTestDispatcher(scheduler))
        val now = { 1_000L + scheduler.currentTime }
        fun start() = GitHubReleaseChecks(directory, scope, now, now)
        try {
            val checks = start()
            val failure = runCatching {
                checks.get("first") { response(429, "X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "42") }
            }.exceptionOrNull() as GitHubChecksPaused
            assertEquals(42_000L, failure.untilMillis)

            val restored = start()
            assertEquals(42_000L, restored.pausedUntil.first { it != 0L })
            scheduler.runCurrent()
            scheduler.advanceTimeBy(40_999L)
            assertEquals(42_000L, restored.pausedUntil.value)
            scheduler.advanceTimeBy(1L)
            scheduler.runCurrent()
            assertEquals(0L, restored.pausedUntil.value)
        } finally {
            scope.cancel()
            scheduler.runCurrent()
        }
    }

    @Test
    fun diskCacheRetainsAtMost64ResponsesAndSupportsFullReleaseLists() = runTest {
        val directory = temp.newFolder()
        val checks = GitHubReleaseChecks(directory, backgroundScope, { 0L }, { 0L }, wait = {})
        val smallUrls = (0 until 64).map { "release-$it" }
        for (url in smallUrls) checks.get(url) { response(200) }

        val body = ByteArray(RELEASE_LIST_MAX_BYTES) { 42 }
        checks.get("large") { PublicResponse(200, body) }
        val restarted = GitHubReleaseChecks(directory, backgroundScope, { 0L }, { 0L })
        val large = restarted.get("large", cacheOnly = true) { error("Release list should be on disk") }
        assertArrayEquals(body, large.body)
        val evicted = smallUrls.count { url ->
            runCatching { restarted.get(url, cacheOnly = true) { error("Cache-only checks should make no requests") } }
                .exceptionOrNull() is GitHubReleaseNotCached
        }
        assertEquals(1, evicted)
    }

    @Test
    fun cacheOnlyReturnsExpired404OrTypedMiss() = runTest {
        val directory = temp.newFolder()
        var now = 100_000L
        fun start() = GitHubReleaseChecks(directory, backgroundScope, { now }, { now })
        start().get("missing-release") { response(404) }

        now += GitHubReleaseChecks.FRESH_MS
        val checks = start()
        val cached = checks.get("missing-release", revalidate = true, cacheOnly = true) {
            error("Cache-only checks should make no requests")
        }
        assertEquals(404, cached.status)
        assertEquals("payload", cached.body.decodeToString())
        val failure = runCatching {
            checks.get("uncached", cacheOnly = true) { error("Cache-only checks should make no requests") }
        }.exceptionOrNull()
        assertTrue(failure is GitHubReleaseNotCached)
    }

    @Test
    fun pauseTimeRoundsUpInTheFormattersTimeZone() {
        val localTime = SimpleDateFormat("h:mm a", Locale.US).apply { timeZone = TimeZone.getTimeZone("GMT-08:00") }
        assertEquals("4:00 PM", formatGitHubPauseUntil(0, localTime))
        assertEquals("4:01 PM", formatGitHubPauseUntil(1, localTime))
        assertEquals("4:01 PM", formatGitHubPauseUntil(60_000, localTime))
        assertEquals("5:00 PM", formatGitHubPauseUntil(3_599_999, localTime))
    }

    @Test
    fun unrelated403StaysAnHttpFailureAndMissingResetGetsShortBackoff() {
        assertNull(githubPauseUntil(response(403, "X-RateLimit-Remaining" to "12"), 1_000))
        assertNull(githubPauseUntil(response(200, "X-RateLimit-Remaining" to "0"), 1_000))
        assertEquals(61_000L, githubPauseUntil(response(429, "X-RateLimit-Remaining" to "0"), 1_000))
    }

    private fun response(status: Int, vararg headers: Pair<String, String>) =
        PublicResponse(status, "payload".encodeToByteArray(), headers.toMap()::get)
}
