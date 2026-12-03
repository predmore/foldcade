package app.foldcade.localfolder

import app.foldcade.api.plugin.RomFileHashes
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.CRC32
import kotlin.coroutines.cancellation.CancellationException

/** Hash the file's own bytes, in the same form as RomM's per-file digests. */
internal fun readRomHashes(
    game: FolderGame,
    open: () -> InputStream?,
    buffer: ByteArray,
    checkActive: () -> Unit,
): RomFileHashes? {
    val expectedSize = game.sizeBytes
    if (expectedSize != null && expectedSize > MAX_N64_BYTES) return null
    val sha1 = MessageDigest.getInstance("SHA-1")
    val md5 = MessageDigest.getInstance("MD5")
    val crc = CRC32()
    return try {
        open()?.use { stream ->
            var bytes = 0L
            while (true) {
                checkActive()
                val count = stream.read(buffer)
                if (count == -1) break
                bytes += count
                if (bytes > (expectedSize ?: MAX_N64_BYTES)) return null
                sha1.update(buffer, 0, count)
                md5.update(buffer, 0, count)
                crc.update(buffer, 0, count)
            }
            if (bytes == 0L || (expectedSize != null && bytes != expectedSize)) return null
            RomFileHashes(
                fileName = game.displayName,
                sha1 = sha1.digest().toHexString(),
                md5 = md5.digest().toHexString(),
                crc = crc.value.toString(16).padStart(8, '0'),
            )
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        checkActive()
        null
    }
}

private const val MAX_N64_BYTES = 64L * 1024 * 1024
