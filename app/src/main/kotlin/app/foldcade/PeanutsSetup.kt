package app.foldcade

import app.foldcade.plugins.romm.RommSwitchFirmware
import app.foldcade.romm.FirmwareSummary
import app.foldcade.romm.RomProgress
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Only these two files have document IDs. RomM filenames never become paths or IDs. */
internal data class PeanutsFiles(
    val id: String,
    val origin: String,
    val directory: File,
    val firmware: String,
    val expires: Long,
    val checkKeys: Boolean,
    val zip: FirmwareSummary,
) {
    val keysId = "$id/keys"
    val firmwareId = "$id/firmware"

    fun file(documentId: String): File? = when (documentId) {
        keysId -> directory.resolve("prod.keys")
        firmwareId -> directory.resolve("firmware.zip")
        else -> null
    }
}

/**
 * Peanuts 0.2.1 reported generation 16 for FontStandard in 23.0.1 on Thor.
 * Check names only. Its importer also accepts a master key (nx_nca.c, nximport_keys).
 * A filename isn't proof of compatibility. Never block an import or infer other versions.
 */
internal fun checkPeanutsKeys(keys: File, version: List<Int>?): Boolean {
    if (version != listOf(23, 0, 1) || keys.length() !in 1..1024L * 1024) return false
    return keys.useLines { lines ->
        lines.none { line ->
            val name = line.substringBefore('=', "").trim()
            name.equals("key_area_key_application_16", true) || name.equals("master_key_16", true)
        }
    }
}

internal enum class PeanutsProblem { Unavailable, MissingKeys, MissingFirmware, Download, Cancelled }

/**
 * A short-lived, read-only source in Android's file picker. A new session gets new IDs so
 * even a persisted picker grant cannot open files from a later setup or another server.
 * The session only lives in memory. Sweep leftovers after process death on next startup.
 */
internal class PeanutsSetup(
    private val scope: CoroutineScope,
    private val root: File,
    private val origin: () -> String?,
    private val list: suspend () -> RommSwitchFirmware?,
    private val download: suspend (String, FirmwareSummary, Path, ((RomProgress) -> Unit)?) -> Path,
    private val now: () -> Long,
    private val changed: () -> Unit,
) {
    private val gate = Mutex()
    @Volatile private var active: PeanutsFiles? = null

    fun current(): PeanutsFiles? = active?.takeIf { it.origin == origin() && now() < it.expires }

    fun recentlyPrepared(): Boolean = current()?.let { it.expires - now() > LIFETIME - 5 * 60_000 } == true

    suspend fun discard(id: String) = withContext(Dispatchers.IO) {
        gate.withLock {
            if (active?.id == id) clear()
        }
    }

    private fun clear() {
        val previous = active ?: return
        active = null
        previous.directory.deleteRecursively()
        changed()
    }

    suspend fun clean() = gate.withLock {
        val kept = current()
        if (kept == null) clear()
        root.listFiles()?.filter { it != kept?.directory }?.forEach { it.deleteRecursively() }
    }

    suspend fun prepare(
        id: String = UUID.randomUUID().toString(),
        confirmMismatch: suspend () -> Boolean,
        progress: (RomProgress) -> Unit,
    ): PeanutsProblem? = withContext(Dispatchers.IO) {
        gate.withLock {
            val previous = current()
            if (previous == null) clear()
            active = null
            if (previous != null) changed()
            var staging: File? = null
            try {
                val server = list()?.takeIf { !it.failed && it.origin == origin() }
                    ?: return@withLock PeanutsProblem.Unavailable
                val files = server.files.filter { !it.missingFromFs && it.fileSizeBytes > 0 }
                val keys = chooseKeyFile(files, "prod.keys") ?: return@withLock PeanutsProblem.MissingKeys
                val zip = chooseFirmwareZip(files) ?: return@withLock PeanutsProblem.MissingFirmware
                root.mkdirs()
                val dir = Files.createTempDirectory(root.toPath(), "setup-").also { staging = it.toFile() }
                download(server.origin, keys, dir.resolve("prod.keys"), null)
                if (server.origin != origin()) return@withLock PeanutsProblem.Unavailable
                val version = dottedVersion(zip.fileName)
                val checkKeys = checkPeanutsKeys(dir.resolve("prod.keys").toFile(), version)
                if (checkKeys && !confirmMismatch()) return@withLock PeanutsProblem.Cancelled
                if (server.origin != origin()) return@withLock PeanutsProblem.Unavailable
                // Refresh the small keys file every time. Only reuse the large, already verified ZIP
                // when RomM still reports the same checksum and size on the same server.
                val cached = previous?.takeIf {
                    it.origin == server.origin && !zip.md5Hash.isNullOrBlank() && it.zip == zip
                }?.directory?.resolve("firmware.zip")
                if (cached == null || cached.length() != zip.fileSizeBytes || !cached.renameTo(dir.resolve("firmware.zip").toFile())) {
                    previous?.directory?.deleteRecursively()
                    download(server.origin, zip, dir.resolve("firmware.zip"), progress)
                }
                currentCoroutineContext().ensureActive()
                if (server.origin != origin()) return@withLock PeanutsProblem.Unavailable
                val label = version?.joinToString(".")?.let { " $it" }.orEmpty()
                active = PeanutsFiles(id, server.origin, dir.toFile(), "Firmware$label.zip",
                    now() + LIFETIME, checkKeys, zip)
                staging = null
                scope.launch {
                    delay(LIFETIME)
                    clean()
                }
                changed()
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                PeanutsProblem.Download
            } finally {
                previous?.directory?.deleteRecursively()
                staging?.deleteRecursively()
            }
        }
    }

    private companion object {
        const val LIFETIME = 20 * 60 * 1000L
    }
}
