package app.foldcade

import android.os.SystemClock
import app.foldcade.net.PublicHttps
import app.foldcade.net.PublicResponse
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class GitHubChecksPaused(val untilMillis: Long) : IOException("GitHub release checks paused")
internal class GitHubReleaseNotCached : IOException("GitHub release response is not cached")

private const val MINUTE_MS = 60_000L

internal fun githubPauseUntil(response: PublicResponse, nowMillis: Long): Long? {
    if (response.status !in setOf(403, 429) || response.header("X-RateLimit-Remaining")?.trim() != "0") return null
    val resetSeconds = response.header("X-RateLimit-Reset")?.trim()?.toLongOrNull()
    val reset = resetSeconds?.takeIf { it in 1..Long.MAX_VALUE / 1000 }?.times(1000)
    return reset?.takeIf { it > nowMillis } ?: (nowMillis + MINUTE_MS)
}

internal fun formatGitHubPauseUntil(untilMillis: Long, dateFormat: DateFormat): String {
    val extra = (MINUTE_MS - Math.floorMod(untilMillis, MINUTE_MS)) % MINUTE_MS
    return dateFormat.format(Date(untilMillis.coerceAtMost(Long.MAX_VALUE - extra) + extra))
}

/** One queue and bounded response cache for all of Foldcade's GitHub release checks. */
internal class GitHubReleaseChecks(
    cacheDir: File,
    scope: CoroutineScope,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
    private val wallTime: () -> Long = System::currentTimeMillis,
    private val wait: suspend (Long) -> Unit = { delay(it) },
) {
    private val queue = Mutex()
    private val cache = GitHubReleaseCache(cacheDir)
    private val pause = MutableStateFlow(0L)
    val pausedUntil: StateFlow<Long> = pause.asStateFlow()
    private val restoredPause = scope.async(Dispatchers.IO) {
        cache.readPause()?.takeIf { it > wallTime() }?.let { pause.value = it }
    }
    private var nextRequestAt = 0L

    init {
        scope.launch {
            pausedUntil.collectLatest { deadline ->
                if (deadline == 0L) return@collectLatest
                var remaining = deadline - wallTime()
                while (remaining > 0) {
                    delay(remaining)
                    remaining = deadline - wallTime()
                }
                pause.compareAndSet(deadline, 0L)
            }
        }
    }

    fun clearExpiredPause() {
        val deadline = pause.value
        if (deadline != 0L && deadline <= wallTime()) pause.compareAndSet(deadline, 0L)
    }

    suspend fun get(
        url: String,
        revalidate: Boolean = false,
        cacheOnly: Boolean = false,
        takeRequest: () -> Boolean = { true },
        canSend: () -> Boolean = { true },
        request: suspend (Map<String, String>) -> PublicResponse,
    ): PublicResponse = withContext(Dispatchers.IO) {
        restoredPause.await()
        queue.withLock {
            val cached = cache.read(url)
            val now = wallTime()
            val deadline = pause.value
            if (deadline > now) return@withLock cached?.response ?: throw GitHubChecksPaused(deadline)
            if (deadline != 0L) pause.compareAndSet(deadline, 0L)
            if (cacheOnly) return@withLock cached?.response ?: throw GitHubReleaseNotCached()
            if (!revalidate && cached != null && now - cached.fetchedAt in 0 until FRESH_MS) {
                return@withLock cached.response
            }

            if (!canSend() || !takeRequest()) return@withLock cached?.response ?: throw GitHubReleaseNotCached()

            val spacing = nextRequestAt - elapsed()
            if (spacing > 0) wait(spacing)
            val headers = buildMap {
                put("Accept", "application/vnd.github+json")
                cached?.etag?.let { put("If-None-Match", it) }
            }
            currentCoroutineContext().ensureActive()
            if (!canSend()) throw GitHubReleaseNotCached()
            nextRequestAt = elapsed() + 300
            val response = request(headers)
            val fetchedAt = wallTime()
            githubPauseUntil(response, fetchedAt)?.let {
                pause.value = it
                cache.writePause(it)
                return@withLock cached?.response ?: throw GitHubChecksPaused(it)
            }

            val etag = response.header("ETag")?.takeIf { it.length <= MAX_ETAG_LENGTH }
            val entry = when {
                response.status == 304 && cached != null ->
                    cached.copy(etag = etag ?: cached.etag, fetchedAt = fetchedAt)
                response.status == 200 || response.status == 404 ->
                    CachedGitHubRelease(PublicResponse(response.status, response.body), etag, fetchedAt)
                else -> return@withLock response
            }
            cache.write(url, entry)
            entry.response
        }
    }

    companion object {
        internal const val FRESH_MS = 65 * MINUTE_MS
    }
}

private const val MAX_ETAG_LENGTH = 1024

private data class CachedGitHubRelease(val response: PublicResponse, val etag: String?, val fetchedAt: Long)

private class GitHubReleaseCache(private val directory: File) {
    private val pauseFile = File(directory, "pause")

    fun readPause(): Long? = read(pauseFile) { it.readLong() }

    fun writePause(deadline: Long) {
        write(pauseFile) { it.writeLong(deadline) }
    }

    fun read(url: String): CachedGitHubRelease? = read(fileFor(url)) { input ->
        if (input.readInt() != VERSION) return@read null
        val status = input.readInt()
        val fetchedAt = input.readLong()
        val etag = if (input.readBoolean()) input.readUTF() else null
        val length = input.readInt()
        if ((status != 200 && status != 404) || fetchedAt < 0 || length !in 0..RELEASE_LIST_MAX_BYTES) return@read null
        val body = ByteArray(length).also { input.readFully(it) }
        CachedGitHubRelease(PublicResponse(status, body), etag, fetchedAt)
    }

    fun write(url: String, entry: CachedGitHubRelease) {
        val file = fileFor(url)
        val body = entry.response.body
        if (body.size > RELEASE_LIST_MAX_BYTES) {
            file.delete()
            return
        }
        val saved = write(file) { output ->
            output.writeInt(VERSION)
            output.writeInt(entry.response.status)
            output.writeLong(entry.fetchedAt)
            output.writeBoolean(entry.etag != null)
            entry.etag?.let { output.writeUTF(it) }
            output.writeInt(body.size)
            output.write(body)
        }
        if (saved) {
            val files = directory.listFiles { _, name -> name.endsWith(RESPONSE_SUFFIX) }.orEmpty()
            if (files.size > MAX_ENTRIES) {
                files.filter { it != file }.sortedBy { it.lastModified() }.take(files.size - MAX_ENTRIES)
                    .forEach { it.delete() }
            }
        }
    }

    private fun fileFor(url: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.encodeToByteArray())
        val key = digest.joinToString("") { "%02x".format(it) }
        return File(directory, "$key$RESPONSE_SUFFIX")
    }

    private fun <T> read(file: File, block: (DataInputStream) -> T): T? = try {
        DataInputStream(file.inputStream().buffered()).use(block)
    } catch (_: IOException) {
        null
    }

    private fun write(file: File, block: (DataOutputStream) -> Unit): Boolean {
        // The release check queue serializes writes to this staging file.
        val staging = File(directory, "staging")
        return try {
            Files.createDirectories(directory.toPath())
            staging.outputStream().use { stream ->
                DataOutputStream(stream.buffered()).use { output ->
                    block(output)
                    output.flush()
                    stream.fd.sync()
                }
            }
            Files.move(staging.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            true
        } catch (_: IOException) {
            false
        } finally {
            staging.delete()
        }
    }

    companion object {
        private const val VERSION = 1
        private const val RESPONSE_SUFFIX = ".response"
        // A full catalog and the registry’s separate notes endpoints fit in one cache.
        private const val MAX_ENTRIES = 64
    }
}

internal suspend fun GitHubReleaseChecks.githubReleaseResponse(
    url: String,
    maxBytes: Int,
    revalidate: Boolean,
    followRedirects: Boolean = true,
    cacheOnly: Boolean = false,
    takeRequest: () -> Boolean = { true },
    canSend: () -> Boolean = { true },
): PublicResponse =
    get(url, revalidate, cacheOnly, takeRequest, canSend) { headers ->
        PublicHttps(setOf("api.github.com"), followRedirects = followRedirects).use { http ->
            http.get(url, headers = headers, maxBytes = maxBytes)
        }
    }
