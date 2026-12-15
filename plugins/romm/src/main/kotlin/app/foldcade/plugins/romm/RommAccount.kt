package app.foldcade.plugins.romm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** What the saved RomM connection knows about its player, for the host. */
object RommAccount {
    /**
     * The RetroAchievements username linked on RomM (`ra_username`, read with `me.read`), or null when
     * there is no connection, no link, no scope or no answer. Only ever a hint: it never signs anything in.
     */
    suspend fun retroAchievementsUser(wiring: RommWiring? = RommPlugins.wiring): String? {
        val current = wiring?.takeIf { it.origin.isNotBlank() } ?: return null
        val token = runInterruptible(Dispatchers.IO) {
            current.tokenSource.accessToken()?.trim()?.removePrefix("Bearer ")?.trim()?.ifEmpty { null }
        } ?: return null
        val ops = current.open(current.origin) { token }
        return try {
            ops.me().raUsername?.trim()?.takeIf { it.isNotEmpty() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Unreachable, refused or malformed: no hint this time.
            null
        } finally {
            ops.close()
        }
    }
}
