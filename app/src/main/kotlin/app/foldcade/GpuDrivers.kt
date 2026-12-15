package app.foldcade

import app.foldcade.net.PublicHttps
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A graphics driver Foldcade can give an emulator: native code the emulator loads, so it is pinned like an APK.
 * One exact file by URL, size and SHA-256, tested on the Thor. Foldcade only downloads and checks it; it never
 * opens, unpacks or loads it. The device plugin pins the same size and hash, and places it for the emulator.
 */
internal data class PinnedDriver(val id: String, val packageName: String, val url: String, val size: Long, val sha256: String)

internal object GpuDriverCatalog {
    /**
     * Banners-Turnip v27.0.0-20261212: Mesa main 8314cf0 built for KGSL by the project's GitHub Actions
     * (https://github.com/The412Banner/Banners-Turnip, GPL-3.0). GitHub's own asset digest matches. Hokkaido 0.8.1
     * ran Switch 2 games on it on the Thor (Adreno 740), where the stock Qualcomm driver crashes them.
     */
    val hokkaidoTurnip = PinnedDriver(
        id = "hokkaido.turnip",
        packageName = "dev.lichii.android",
        url = "https://github.com/The412Banner/Banners-Turnip/releases/download/v27.0.0-20261212/Turnip-v27.0.0-20261212.zip",
        size = 2_597_027L,
        sha256 = "675cf8e3ebac0110cd891f43a9c3fa888409ea94fba4c15bf027d74db32b30e0",
    )

    fun forPackage(packageName: String): PinnedDriver? = hokkaidoTurnip.takeIf { it.packageName == packageName }
}

/** Keeps one verified copy per pinned driver. A copy that no longer matches is discarded and fetched again. */
internal class GpuDriverDownload(
    private val directory: () -> File,
    private val fetch: suspend (PinnedDriver, File) -> Unit = { driver, file ->
        PublicHttps(VerifiedReleaseSource.GitHub.downloadHosts).use { it.download(driver.url, file, driver.size) { _, _ -> } }
    },
) {
    private val mutex = Mutex()

    suspend fun verified(driver: PinnedDriver): File = mutex.withLock {
        withContext(Dispatchers.IO) {
            val folder = directory().also { check(it.mkdirs() || it.isDirectory) }
            val file = File(folder, "${driver.sha256}.zip")
            if (matches(file, driver)) return@withContext file
            file.delete()
            val partial = File(folder, "download.part")
            try {
                fetch(driver, partial)
                if (!matches(partial, driver)) throw IOException("Driver download didn't match its pin")
                if (!partial.renameTo(file)) throw IOException("Cannot keep driver")
            } finally {
                partial.delete()
            }
            file
        }
    }

    companion object {
        fun matches(file: File, driver: PinnedDriver): Boolean =
            file.isFile && file.length() == driver.size && sha256(file) == driver.sha256

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
