package app.foldcade.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.IOException
import java.io.File
import java.time.Duration
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * GETs from a fixed list of public hosts, over HTTPS only.
 *
 * A host in [hosts] matches exactly. An entry that starts with a dot, such as
 * `.steamgriddb.com`, matches that domain's subdomains. A request, or any
 * redirect hop, to another host or to plain http fails before it is sent.
 * OkHttp drops an `Authorization` header when a redirect changes host, so a
 * key sent to one API does not follow a redirect onto an image CDN.
 */
class PublicHttps(
    private val hosts: Set<String>,
    connectTimeout: Duration = Duration.ofSeconds(10),
    readTimeout: Duration = Duration.ofSeconds(20),
    followRedirects: Boolean = true,
) : AutoCloseable {
    private val http = HttpStack.client(
        connectTimeout = connectTimeout,
        readTimeout = readTimeout,
        writeTimeout = readTimeout,
        followRedirects = followRedirects,
        followSslRedirects = false,
        network = listOf(HostGuard(hosts)),
    )

    /** True when [url] is HTTPS to one of [hosts]. Nothing is sent. */
    fun allows(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.isHttps && hostAllowed(hosts, parsed.host)
    }

    /**
     * One GET. Any status comes back, so a caller can read a 404 as a miss.
     * A body over [maxBytes] fails with [PublicHttpsException], as does a
     * refused address or an unreachable host. Cancelling the caller cancels the call.
     */
    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = MAX_BODY_BYTES,
    ): PublicResponse = withContext(Dispatchers.IO) {
        call(url, "GET", headers) { open ->
            val response = { bytes: ByteArray -> PublicResponse(open.code, bytes, open.headers::get) }
            val body = open.body ?: return@call response(ByteArray(0))
            val declared = body.contentLength()
            if (declared > maxBytes) throw PublicHttpsException("Body is over $maxBytes bytes")
            val bytes = body.byteStream().use { stream ->
                val read = stream.readNBytes(maxBytes + 1)
                if (read.size > maxBytes) throw PublicHttpsException("Body is over $maxBytes bytes")
                read
            }
            response(bytes)
        }
    }

    /**
     * One form POST, `application/x-www-form-urlencoded`, read as [get] reads. The fields go in the
     * body only, never the URL, so a password stays out of logs and history.
     */
    suspend fun postForm(
        url: String,
        fields: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = MAX_BODY_BYTES,
    ): PublicResponse = withContext(Dispatchers.IO) {
        val form = okhttp3.FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        call(url, "POST", headers, form) { open ->
            val body = open.body ?: return@call PublicResponse(open.code, ByteArray(0), open.headers::get)
            if (body.contentLength() > maxBytes) throw PublicHttpsException("Body is over $maxBytes bytes")
            val bytes = body.byteStream().use { stream ->
                val read = stream.readNBytes(maxBytes + 1)
                if (read.size > maxBytes) throw PublicHttpsException("Body is over $maxBytes bytes")
                read
            }
            PublicResponse(open.code, bytes, open.headers::get)
        }
    }

    /** One HEAD request's status, so a caller can check an image exists without its bytes. */
    suspend fun status(url: String, headers: Map<String, String> = emptyMap()): Int = withContext(Dispatchers.IO) {
        call(url, "HEAD", headers) { it.code }
    }

    /** Streams a bounded public download to [file]. Cancellation closes the response body. */
    suspend fun download(
        url: String,
        file: File,
        maxBytes: Long,
        onProgress: (Long, Long?) -> Unit,
    ) = withContext(Dispatchers.IO) {
        call(url, "GET", emptyMap()) { response ->
            if (!response.isSuccessful) throw PublicHttpsException("HTTP ${response.code}")
            val body = response.body ?: throw PublicHttpsException("Empty download")
            body.downloadTo(file, maxBytes, onProgress)
        }
    }

    private suspend fun <T> call(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: okhttp3.RequestBody? = null,
        read: (Response) -> T,
    ): T {
        if (!allows(url)) throw PublicHttpsException("Refused $url")
        val request = Request.Builder().url(url).method(method, body).apply {
            headers.forEach { (name, value) -> header(name, value) }
        }.build()
        return try {
            http.newCall(request).readResponse(read)
        } catch (e: IOException) {
            throw PublicHttpsException(e.message ?: "Unreachable", e)
        }
    }

    override fun close() {
        http.dispatcher.executorService.shutdown()
        http.connectionPool.evictAll()
    }

    companion object {
        const val MAX_BODY_BYTES: Int = 8 * 1024 * 1024
    }
}

class PublicResponse(
    val status: Int,
    val body: ByteArray,
    val header: (String) -> String? = { null },
)

class PublicHttpsException(message: String, cause: Throwable? = null) : IOException(message, cause)

internal fun hostAllowed(hosts: Set<String>, host: String): Boolean {
    val name = host.lowercase().removeSuffix(".")
    return hosts.any { entry ->
        val allowed = entry.lowercase()
        if (allowed.startsWith(".")) name.endsWith(allowed) && name.length > allowed.length else name == allowed
    }
}

/** Refuses every hop that is not HTTPS to an allowed host, redirects included. */
private class HostGuard(private val hosts: Set<String>) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        if (!url.isHttps || !hostAllowed(hosts, url.host)) {
            throw PublicHttpsException("Refused ${url.scheme}://${url.host}")
        }
        return chain.proceed(chain.request())
    }
}

/** Keep cancellation attached until the body is consumed, not just until headers arrive. */
internal suspend fun <T> Call.readResponse(read: (Response) -> T): T = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            if (continuation.isCancelled) { response.close(); return }
            try {
                val result = response.use(read)
                continuation.resume(result)
            } catch (e: Exception) {
                if (!continuation.isCancelled) continuation.resumeWithException(e)
            }
        }

        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isCancelled) return
            continuation.resumeWithException(e)
        }
    })
}

/** Enforces both declared and actual size limits; callers own response and partial-file cleanup. */
internal fun ResponseBody.downloadTo(file: File, maxBytes: Long, onProgress: (Long, Long?) -> Unit) {
    val total = contentLength().takeIf { it >= 0 }
    if (total != null && total > maxBytes) throw PublicHttpsException("Download is too large")
    byteStream().use { input ->
        file.outputStream().use { output ->
            var bytes = 0L
            var lastPercent = -1
            val buffer = ByteArray(64 * 1024)
            onProgress(0, total)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                bytes += count
                if (bytes > maxBytes) throw PublicHttpsException("Download is too large")
                output.write(buffer, 0, count)
                val percent = total?.takeIf { it > 0 }?.let { (bytes * 100 / it).toInt() } ?: (bytes / (256 * 1024)).toInt()
                if (percent != lastPercent) { lastPercent = percent; onProgress(bytes, total) }
            }
            if (bytes == 0L || (total != null && bytes != total)) throw PublicHttpsException("Incomplete download")
            output.fd.sync()
            onProgress(bytes, total ?: bytes)
        }
    }
}
