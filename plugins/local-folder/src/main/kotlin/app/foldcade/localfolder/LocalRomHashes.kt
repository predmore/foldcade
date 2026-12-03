package app.foldcade.localfolder

import app.foldcade.api.plugin.RomFileHashes
import app.foldcade.api.plugin.RomFileIdentity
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
): LocalRomProbe? {
    if (game.platformId in setOf("gamecube", "wii")) {
        return readDiscId(game, open, checkActive)?.let { LocalRomProbe(identity = it) }
    }
    val maxBytes = if (game.platformId == "nintendo-ds") 512L * 1024 * 1024 else MAX_CARTRIDGE_BYTES
    val expectedSize = game.sizeBytes
    if (expectedSize != null && expectedSize > maxBytes) return null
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
                if (bytes > (expectedSize ?: maxBytes)) return null
                sha1.update(buffer, 0, count)
                md5.update(buffer, 0, count)
                crc.update(buffer, 0, count)
            }
            if (bytes == 0L || (expectedSize != null && bytes != expectedSize)) return null
            LocalRomProbe(hashes = RomFileHashes(
                fileName = game.displayName,
                sha1 = sha1.digest().toHexString(),
                md5 = md5.digest().toHexString(),
                crc = crc.value.toString(16).padStart(8, '0'),
            ))
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        checkActive()
        null
    }
}

private const val MAX_CARTRIDGE_BYTES = 64L * 1024 * 1024


internal fun supportsRomIdentity(platform: String, extension: String?): Boolean = extension in when (platform) {
    NINTENDO_64_PLATFORM_ID -> NINTENDO_64_ROM_EXTENSIONS
    "game-boy" -> setOf("gb")
    "game-boy-color" -> setOf("gbc")
    "game-boy-advance" -> setOf("gba")
    "nintendo-ds" -> setOf("nds")
    "snes" -> setOf("smc", "sfc")
    "gamecube", "wii" -> setOf("iso", "gcm")
    else -> emptySet()
}

private fun readDiscId(game: FolderGame, open: () -> InputStream?, checkActive: () -> Unit): RomFileIdentity? {
    return try {
        checkActive()
        val header = open()?.use { it.readNBytes(32) } ?: return null
        if (header.size != 32) return null
        val magic = java.nio.ByteBuffer.wrap(header)
        if (magic.getInt(24) != 0x5D1C9EA3 && magic.getInt(28) != 0xC2339F3D.toInt()) return null
        val gameId = String(header, 0, 6, Charsets.US_ASCII).takeIf { it.matches(Regex("[A-Z0-9]{6}")) } ?: return null
        RomFileIdentity(game.displayName, gameId = gameId)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        checkActive()
        null
    }
}

internal data class LocalRomProbe(val hashes: RomFileHashes? = null, val identity: RomFileIdentity? = null)
