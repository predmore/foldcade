package app.foldcade

import android.os.SystemClock
import app.foldcade.net.PublicHttps
import app.foldcade.net.PublicResponse
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class GitHubChecksPaused(val untilMillis: Long) : IOException("GitHub release checks paused")

internal fun githubPauseUntil(response: PublicResponse, nowMillis: Long): Long? {
    if (response.status !in setOf(403, 429) || response.header("X-RateLimit-Remaining")?.trim() != "0") return null
    val resetSeconds = response.header("X-RateLimit-Reset")?.trim()?.toLongOrNull()
    val reset = resetSeconds?.takeIf { it in 1..Long.MAX_VALUE / 1000 }?.times(1000)
    return reset?.takeIf { it > nowMillis } ?: (nowMillis + 60_000)
}

/** One queue and bounded response cache for all of Foldcade's GitHub release checks. */
internal class GitHubReleaseChecks(
    private val elapsed: () -> Long,
    private val wallTime: () -> Long,
    private val wait: suspend (Long) -> Unit = { delay(it) },
) {
    private data class Entry(val response: PublicResponse, val etag: String?, val checkedAt: Long)

    private val queue = Mutex()
    private val cache = LinkedHashMap<String, Entry>(32, 0.75f, true)
    private var pausedUntil = 0L
    private var nextRequestAt = 0L

    suspend fun get(
        url: String,
        revalidate: Boolean = false,
        request: suspend (Map<String, String>) -> PublicResponse,
    ): PublicResponse = queue.withLock {
        val cached = cache[url]
        if (!revalidate && cached != null && elapsed() - cached.checkedAt < FRESH_MS) return@withLock cached.response
        if (wallTime() < pausedUntil) throw GitHubChecksPaused(pausedUntil)

        val spacing = nextRequestAt - elapsed()
        if (spacing > 0) wait(spacing)
        nextRequestAt = elapsed() + 300

        val headers = buildMap {
            put("Accept", "application/vnd.github+json")
            cached?.etag?.let { put("If-None-Match", it) }
        }
        val response = request(headers)
        githubPauseUntil(response, wallTime())?.let {
            pausedUntil = it
            throw GitHubChecksPaused(it)
        }

        val entry = when {
            response.status == 304 && cached != null ->
                cached.copy(etag = response.header("ETag") ?: cached.etag, checkedAt = elapsed())
            response.status == 200 || response.status == 404 ->
                Entry(PublicResponse(response.status, response.body), response.header("ETag"), elapsed())
            else -> return@withLock response
        }
        cache[url] = entry
        if (cache.size > 32) cache.remove(cache.keys.first())
        entry.response
    }

    companion object {
        internal const val FRESH_MS = 65 * 60_000L
        val shared = GitHubReleaseChecks(SystemClock::elapsedRealtime, System::currentTimeMillis)
    }
}

internal suspend fun githubReleaseResponse(
    url: String,
    maxBytes: Int,
    revalidate: Boolean,
    followRedirects: Boolean = true,
): PublicResponse =
    GitHubReleaseChecks.shared.get(url, revalidate) { headers ->
        PublicHttps(setOf("api.github.com"), followRedirects = followRedirects).use { http ->
            http.get(url, headers = headers, maxBytes = maxBytes)
        }
    }
