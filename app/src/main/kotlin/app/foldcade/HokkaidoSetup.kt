package app.foldcade

import app.foldcade.plugins.romm.RommSwitchFirmware
import app.foldcade.romm.FirmwareSummary
import app.foldcade.romm.RomProgress
import java.io.File
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal enum class HokkaidoResult { NEEDED, READY, REFUSED }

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
    private val request: suspend (HokkaidoFile, File?) -> HokkaidoResult?,
    private val refusedFirmware: () -> Set<String>,
    private val rememberRefusedFirmware: (String) -> Unit,
) {
    private val gate = Mutex()

    suspend fun prepare(managed: () -> Boolean) = withContext(Dispatchers.IO) {
        gate.withLock {
            try {
                val server = origin() ?: return@withLock
                if (!managed()) return@withLock
                val missing = HokkaidoFile.entries.filter { request(it, null) == HokkaidoResult.NEEDED }
                if (missing.isEmpty()) return@withLock
                val refused = refusedFirmware()
                fun key(file: FirmwareSummary) = refusedFirmwareKey(server, file)
                fun RommSwitchFirmware.available() = files.filterNot { key(it) in refused }
                // A server with no Switch 2 section, or one that fails, still falls back to Switch. What either
                // listing found before the shared timeout is kept.
                var primary = emptyList<FirmwareSummary>()
                var fallback = emptyList<FirmwareSummary>()
                withTimeoutOrNull(5.seconds) {
                    primary = switch2()?.takeIf { it.origin == server && !it.failed }?.available().orEmpty()
                    if (missing.any { it.choose(primary) == null }) {
                        fallback = switch()?.takeIf { it.origin == server && !it.failed }?.available().orEmpty()
                    }
                }
                if (primary.isEmpty() && fallback.isEmpty()) return@withLock
                for (item in missing) {
                    val file = item.choose(primary) ?: item.choose(fallback) ?: continue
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
                    if (request(item, target) == HokkaidoResult.REFUSED) rememberRefusedFirmware(key(file))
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
