package app.foldcade

import app.foldcade.plugins.romm.RommSwitchFirmware
import app.foldcade.romm.FirmwareSummary
import app.foldcade.romm.RomProgress
import java.io.File
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class HokkaidoFile(val limit: Long) {
    KEYS(1L shl 20), FIRMWARE(1L shl 30);

    fun choose(files: List<FirmwareSummary>): FirmwareSummary? {
        val available = files.filter { !it.missingFromFs && it.fileSizeBytes in 1..limit }
        return when (this) {
            KEYS -> chooseKeyFile(available, "prod.keys")
            FIRMWARE -> chooseFirmwareZip(available)
        }
    }
}

/** Optional pre-launch work. Each destination is independent, including its fallback to Switch. */
internal class HokkaidoSetup(
    private val directory: File,
    private val origin: () -> String?,
    private val switch2: suspend () -> RommSwitchFirmware?,
    private val switch: suspend () -> RommSwitchFirmware?,
    private val download: suspend (String, FirmwareSummary, Path, ((RomProgress) -> Unit)?) -> Path,
    private val needed: suspend (HokkaidoFile, File?) -> Boolean?,
) {
    private val gate = Mutex()

    suspend fun prepare(managed: () -> Boolean) = withContext(Dispatchers.IO) {
        gate.withLock {
            try {
                val server = origin() ?: return@withLock
                if (!managed()) return@withLock
                val missing = HokkaidoFile.entries.filter { needed(it, null) == true }
                if (missing.isEmpty()) return@withLock
                val primary = switch2()?.takeIf { it.origin == server && !it.failed } ?: return@withLock
                val fallback = if (missing.any { it.choose(primary.files) == null }) {
                    switch()?.takeIf { it.origin == server && !it.failed }?.files.orEmpty()
                } else emptyList()
                for (item in missing) {
                    val file = item.choose(primary.files) ?: item.choose(fallback) ?: continue
                    if (origin() != server) return@withLock
                    directory.mkdirs()
                    val target = directory.resolve(item.name)
                    try {
                        download(server, file, target.toPath(), null)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        continue
                    }
                    currentCoroutineContext().ensureActive()
                    if (origin() != server || !managed()) return@withLock
                    needed(item, target)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Offline, unavailable or unverified. Hokkaido can still open normally.
            } finally {
                directory.deleteRecursively()
            }
        }
    }
}
