package app.foldcade

import app.foldcade.plugins.romm.RommSwitchFirmware
import app.foldcade.romm.FirmwareSummary
import app.foldcade.romm.RomProgress
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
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
    val origin: String,
    val directory: File,
    val firmware: String,
    val expires: Long,
    val checkKeys: Boolean,
    val zip: FirmwareSummary,
) {
    // A persisted grant cannot follow the user to a different server.
    val id = "romm-" + md5Hex(origin.toByteArray())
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

/** A complete pair stays available for the picker. Startup sweeps abandoned private copies. */
internal class PeanutsSetup(
    private val scope: CoroutineScope,
    private val root: File,
    private val origin: () -> String?,
    private val list: suspend () -> RommSwitchFirmware?,
    private val download: suspend (String, FirmwareSummary, Path, ((RomProgress) -> Unit)?) -> Path,
    private val now: () -> Long,
    private val hasBuilds: () -> Boolean,
    private val changed: () -> Unit,
) {
    private val gate = Mutex()
    private var missingPairOrigin: String? = null
    @Volatile private var staged: PeanutsFiles? = null

    fun current(): PeanutsFiles? = staged?.takeIf {
        it.origin == origin() && !hasBuilds() && now() < it.expires &&
            it.file(it.keysId)?.isFile == true && it.file(it.firmwareId)?.isFile == true
    }

    suspend fun clean() = gate.withLock { sweep() }

    private fun sweep() {
        if (staged != null && current() == null) {
            staged = null
            changed()
        }
        root.listFiles()?.filter { it != staged?.directory }?.forEach { it.deleteRecursively() }
    }

    private fun reuseZip(zip: FirmwareSummary, target: Path): Boolean {
        val source = current()?.takeIf { !zip.md5Hash.isNullOrBlank() && it.zip.md5Hash == zip.md5Hash }
            ?.directory?.resolve("firmware.zip") ?: return false
        if (source.length() != zip.fileSizeBytes) return false
        return try {
            Files.createLink(target, source.toPath())
            true
        } catch (_: IOException) {
            false
        } catch (_: UnsupportedOperationException) {
            false
        }
    }

    /** Stage privately so an interrupted refresh never exposes a partial pair. */
    suspend fun prepare(onFailure: () -> Unit = {}, progress: (RomProgress) -> Unit): PeanutsFiles? = withContext(Dispatchers.IO) {
        gate.withLock {
            try {
                val expected = origin()?.takeUnless { hasBuilds() } ?: return@withLock null
                if (missingPairOrigin == expected) return@withLock null
                val server = list()?.takeIf { it.origin == expected && expected == origin() }
                    ?: return@withLock null
                if (server.failed) {
                    onFailure()
                    return@withLock null
                }
                val files = server.files.filter { !it.missingFromFs && it.fileSizeBytes > 0 }
                val keys = chooseKeyFile(files, "prod.keys")
                val zip = chooseFirmwareZip(files)
                if (keys == null || zip == null) {
                    missingPairOrigin = expected
                    return@withLock null
                }
                root.mkdirs()
                val dir = Files.createTempDirectory(root.toPath(), "setup-")
                suspend fun fetch(file: FirmwareSummary, target: Path, report: ((RomProgress) -> Unit)?): Path? = try {
                    download(expected, file, target, report)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (origin() == expected) onFailure()
                    null
                }
                val keyFile = fetch(keys, dir.resolve("prod.keys"), null) ?: return@withLock null
                if (expected != origin() || hasBuilds()) return@withLock null
                val version = dottedVersion(zip.fileName)
                val checkKeys = checkPeanutsKeys(keyFile.toFile(), version)
                val target = dir.resolve("firmware.zip")
                if (!reuseZip(zip, target) && fetch(zip, target, progress) == null) return@withLock null
                currentCoroutineContext().ensureActive()
                if (expected != origin() || hasBuilds()) return@withLock null
                val label = version?.joinToString(".")?.let { " $it" }.orEmpty()
                staged = PeanutsFiles(expected, dir.toFile(), "Firmware$label.zip", now() + LIFETIME, checkKeys, zip)
                changed()
                scope.launch {
                    delay(LIFETIME)
                    clean()
                }
                current()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A local staging error says nothing about the server.
                null
            } finally {
                sweep()
            }
        }
    }

    private companion object {
        const val LIFETIME = 24 * 60 * 60 * 1000L
    }
}
