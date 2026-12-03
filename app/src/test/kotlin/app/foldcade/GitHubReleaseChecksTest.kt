package app.foldcade

import app.foldcade.net.PublicResponse
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class GitHubReleaseChecksTest {
    @Test
    fun repeatedChecksReuseResponseAndRevalidateAfterExpiry() = runBlocking {
        var elapsed = 0L
        val checks = GitHubReleaseChecks({ elapsed }, { 0L })
        val first = checks.get("first") { headers ->
            assertNull(headers["If-None-Match"])
            response(200, "ETag" to "release-tag")
        }

        elapsed += 60 * 60_000L
        assertSame(first, checks.get("first") { error("Fresh response should be reused") })

        elapsed = GitHubReleaseChecks.FRESH_MS
        assertSame(first, checks.get("first") { headers ->
            assertEquals("release-tag", headers["If-None-Match"])
            response(304)
        })
        assertSame(first, checks.get("first") { error("304 should renew freshness") })
    }

    @Test
    fun explicitCheckRevalidatesEvenWhenBrowsingWouldUseCachedResponse() = runBlocking {
        var elapsed = 0L
        val checks = GitHubReleaseChecks({ elapsed }, { 0L }, wait = { elapsed += it })
        checks.get("first") { response(200, "ETag" to "old-tag") }
        val updated = checks.get("first", revalidate = true) { headers ->
            assertEquals("old-tag", headers["If-None-Match"])
            response(200, "ETag" to "new-tag")
        }
        assertSame(updated, checks.get("first") { error("Updated response should be reused") })
    }

    @Test
    fun simultaneousChecksShareOneRequestPerEndpointAndAreSpaced() = runBlocking {
        var elapsed = 0L
        val checks = GitHubReleaseChecks({ elapsed }, { 0L }, wait = { elapsed += it })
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
    fun exhausted403And429PauseOtherEndpointsUntilGitHubReset() = runBlocking {
        for (status in listOf(403, 429)) {
            var now = 1_000L
            val checks = GitHubReleaseChecks({ now }, { now })
            val first = runCatching {
                checks.get("first") {
                    response(status, "X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "42")
                }
            }.exceptionOrNull() as GitHubChecksPaused
            assertEquals(42_000L, first.untilMillis)

            val second = runCatching {
                checks.get("second", revalidate = true) { error("Rate limit should pause other endpoints") }
            }.exceptionOrNull() as GitHubChecksPaused
            assertEquals(first.untilMillis, second.untilMillis)

            now = 42_000L
            assertEquals(200, checks.get("second") { response(200) }.status)
        }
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
