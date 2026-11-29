package app.foldcade

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import app.foldcade.gamestream.GameStreamClient
import app.foldcade.gamestream.GameStreamPairing
import app.foldcade.gamestream.HostApp
import app.foldcade.gamestream.PairOutcome
import app.foldcade.gamestream.PairedHost
import app.foldcade.language.DialogKind
import app.foldcade.language.HostScreen
import app.foldcade.language.PairFailure
import app.foldcade.language.pairFailedDialog
import app.foldcade.language.pairHostDialog
import app.foldcade.net.LanHttp
import app.foldcade.plugins.moonlight.MoonlightApp
import app.foldcade.plugins.moonlight.MoonlightLibrary
import app.foldcade.plugins.moonlight.MoonlightPlayer
import app.foldcade.plugins.moonlight.Poster
import app.foldcade.plugins.moonlight.moonlightApp
import app.foldcade.plugins.moonlight.moonlightPosterUri
import java.io.File
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Moonlight's computers as Foldcade knows them: the watcher that asks how each
 * is, the ones Foldcade paired with itself, and the apps those list.
 *
 * Pairing makes this device a GameStream client of its own, next to
 * Moonlight, so a computer's apps list themselves without a shortcut each.
 * Moonlight still streams them: a listed app starts the same way a pinned one does.
 */
internal class MoonlightStreams(
    private val context: Context,
    private val store: SessionStore,
    private val scope: CoroutineScope,
    private val shell: () -> ShellController,
    private val library: () -> MoonlightLibrary?,
    /** Puts the library's catalog back on the shelf. Off the main thread. */
    private val refreshShelf: suspend (reportedHost: String?) -> Unit,
    /** The computer [hostKey]'s box art may be found now, or is gone: ask again. Main thread. */
    private val refreshArt: (hostKey: String) -> Unit,
    private val artWork: StorageArtWork = StorageArtWork(),
) {
    @Volatile
    private var identity: GameStreamIdentity? = null

    @Volatile
    private var client: GameStreamClient = GameStreamClient(LanHttp(), store.gameStreamClientId())

    @Volatile
    private var paired: List<PairedStreamHost> = emptyList()

    private var pairing: Job? = null

    /** Pairings, and the apps they list, change one at a time. */
    private val changing = Mutex()

    /** Paired computers that listed their apps since Foldcade started. */
    private val listedOnce = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    val hosts: MoonlightHosts = MoonlightHosts(
        context = context,
        client = { client },
        scope = scope,
        active = { paired.isNotEmpty() || moonlightInstalled() || discoverApkPlugins(context.packageManager).any { it.supported } },
        publish = { shell().setMoonlightHosts(it) },
        onApps = ::listed,
        remembered = store.streamAddresses(),
        onLocated = store::setStreamAddresses,
    )

    /** Box art for tiles: Moonlight's own poster, then what a paired computer keeps. */
    private val artDir = File(context.cacheDir, "moonlight/art")

    /**
     * The pairings and apps saved last time, before any computer answers. Pairings
     * made with a key this device no longer has are dropped. Off the main thread.
     */
    suspend fun restore(names: Map<String, String>) {
        val found = try {
            GameStreamIdentity.existing()
        } catch (failure: GeneralSecurityException) {
            Log.w("Foldcade", "GameStream key unreadable", failure)
            null
        } catch (failure: ProviderException) {
            Log.w("Foldcade", "GameStream key unreadable", failure)
            null
        }
        found?.let(::use)
        paired = store.pairedStreamHosts(found?.fingerprint)
        val keys = paired.map { it.key }.toSet()
        library()?.replaceListed(pairedStreamApps(store.listedStreamApps(), keys))
        hosts.knowPaired(paired)
        hosts.knowNames(names)
        val known = paired.associate { it.key to MoonlightHost(it.name, online = null) } +
            names.mapKeys { it.key.lowercase(Locale.ROOT) }.mapValues { MoonlightHost(it.value, online = null) }
        withContext(Dispatchers.Main.immediate) {
            shell().setPairedHosts(keys)
            shell().setMoonlightHosts(known)
        }
    }

    /**
     * Pairs with the computer [key]: shows a code for the user to type into Sunshine
     * or Apollo there, and waits. Main thread.
     */
    fun pair(key: String, screen: HostScreen) {
        pairing?.cancel()
        val name = shell().moonlightHosts[key]?.name ?: return
        pairing = scope.launch {
            val at = hosts.locate(key)
            val outcome = if (at == null) {
                PairOutcome.Unreachable
            } else {
                try {
                    val me = identity ?: GameStreamIdentity.load().also(::use)
                    val steps = GameStreamPairing(me)
                    val pin = steps.newPin()
                    val shown = withContext(Dispatchers.Main.immediate) { shell().present(pairHostDialog(name, pin, key, screen)) }
                    // A code no one can see would hold the computer's pairing for five minutes.
                    if (!shown) return@launch
                    steps.pair(client.pairLink(at.address, at.httpsPort), pin)
                } catch (failure: GeneralSecurityException) {
                    Log.w("Foldcade", "GameStream pairing failed", failure)
                    PairOutcome.Refused
                } catch (failure: ProviderException) {
                    Log.w("Foldcade", "GameStream pairing failed", failure)
                    PairOutcome.Refused
                }
            }
            Log.i("Foldcade", "moonlight-pair $name ${outcome::class.simpleName}")
            withContext(Dispatchers.Main.immediate) {
                val dialog = shell().model.dialog
                if (dialog?.kind == DialogKind.PairHost && dialog.subject == key) shell().dismissDialog()
                when (outcome) {
                    is PairOutcome.Paired -> Unit
                    PairOutcome.WrongPin -> shell().present(pairFailedDialog(name, PairFailure.WrongPin, screen))
                    PairOutcome.Refused -> shell().present(pairFailedDialog(name, PairFailure.Refused, screen))
                    PairOutcome.Unreachable -> shell().present(pairFailedDialog(name, PairFailure.Unreachable, screen))
                }
            }
            if (outcome is PairOutcome.Paired && at != null) {
                val me = identity ?: return@launch
                changing.withLock {
                    keep(paired.filter { it.key != key } + PairedStreamHost(at.uuid, name, at.httpsPort, outcome.serverCertificate), me)
                }
            }
        }
    }

    /** Not now on the code: the host drops its half on its own. Main thread. */
    fun cancelPairing() {
        pairing?.cancel()
        pairing = null
    }

    /**
     * Stops listing [key]'s apps. Its tiles leave with them, except games pinned
     * in Moonlight. The computer keeps this device in its client list until the
     * user removes it there: Sunshine has no way for a client to leave.
     */
    fun forget(key: String) {
        scope.launch {
            val me = identity ?: return@launch
            changing.withLock {
                keep(paired.filter { it.key != key }, me)
                val rest = store.listedStreamApps().filter { it.hostUuid.lowercase(Locale.ROOT) != key }
                store.setListedStreamApps(rest)
                library()?.replaceListed(rest)
                listedOnce.remove(key)
                artWork.read { File(artDir, key).deleteRecursively() }
            }
            hosts.forget(key)
            withContext(Dispatchers.Main.immediate) { refreshArt(key) }
            refreshShelf(null)
        }
    }

    /**
     * Where [app]'s box art is: Moonlight's poster when it has one, else this
     * device's copy of the host's, fetched once from a paired computer. Off the main thread.
     */
    suspend fun poster(app: MoonlightApp): Poster = artWork.read { fetchPoster(app) }

    private suspend fun fetchPoster(app: MoonlightApp): Poster {
        moonlightPosterUri(app.hostUuid, app.appId).takeIf { moonlightPosterExists(context, it) }?.let { return Poster.At(it) }
        val key = app.hostUuid.lowercase(Locale.ROOT)
        val file = File(File(artDir, key), "${app.appId}.png")
        if (file.isFile) return Poster.At(Uri.fromFile(file).toString())
        val host = paired.firstOrNull { it.key == key } ?: return Poster.None
        // Until the computer answers, its art is not known to be missing.
        val at = hosts.lastAt(key) ?: return Poster.NotYet
        val bytes = client.boxArt(PairedHost(at.address, host.httpsPort, host.certificate), app.appId) ?: return Poster.NotYet
        return withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${app.appId}.tmp")
            temp.writeBytes(bytes)
            if (temp.renameTo(file)) Poster.At(Uri.fromFile(file).toString()) else Poster.NotYet
        }
    }

    /** True for an address [poster] made for a host's box art, which only this app reads. */
    fun isHostArt(uri: String): Boolean {
        val path = Uri.parse(uri).takeIf { it.scheme == "file" }?.path ?: return false
        val file = File(path).canonicalFile
        return file.path.startsWith(artDir.canonicalPath + File.separator)
    }

    private fun use(found: GameStreamIdentity) {
        identity = found
        client = GameStreamClient(LanHttp(), store.gameStreamClientId(), found)
    }

    internal fun pairedHost(uuid: String): PairedStreamHost? = paired.firstOrNull { it.uuid.equals(uuid, ignoreCase = true) }

    /** Reads pairing state directly, so a cold broker call does not depend on library startup. */
    internal suspend fun brokerHosts(): List<BrokerHost> {
        val me = GameStreamIdentity.existing() ?: return emptyList()
        val pairings = brokerPairings(me)
        // Confirm saved addresses still answer before a plugin streams to one: after a DHCP change
        // a cached address can be stale. The whole check gets one short budget, so an offline
        // computer can't hold the binder thread. Anything not confirmed in time, or not answering,
        // keeps its last address, and the plugin can still report it as unreachable.
        val confirmed = java.util.concurrent.ConcurrentHashMap<String, LocatedHost>()
        kotlinx.coroutines.withTimeoutOrNull(BROKER_LOCATE_BUDGET_MS) {
            for (host in pairings) hosts.locate(host.key)?.let { confirmed[host.key] = it }
        }
        return pairings.mapNotNull { host ->
            val at = confirmed[host.key] ?: hosts.lastAt(host.key) ?: return@mapNotNull null
            BrokerHost(host.uuid, host.name, at.address, app.foldcade.gamestream.GAMESTREAM_HTTP_PORT, host.httpsPort, at.mac)
        }
    }

    internal suspend fun brokerCall(uuid: String, path: String, query: String?): Pair<Int, ByteArray> {
        val me = GameStreamIdentity.existing() ?: throw BrokerFailure("unknown_host", "No Foldcade pairing")
        val pairings = brokerPairings(me)
        val host = pairings.firstOrNull { it.uuid.equals(uuid, ignoreCase = true) }
            ?: throw BrokerFailure("unknown_host", "No Foldcade pairing has this UUID")
        val response = requestLocatedStreamHost(hosts.lastAt(host.key), locate = { hosts.locate(host.key) }) { at ->
            app.foldcade.gamestream.brokerRequest(
                PairedHost(at.address, host.httpsPort, host.certificate), me, store.gameStreamClientId(), path, query,
            )
        }
        return response.status to response.body
    }

    /**
     * The saved pairings, told to the watcher in the same step. Pairing and forgetting take the
     * same lock, so a broker call can't hand the watcher a computer that was just forgotten.
     */
    private suspend fun brokerPairings(me: GameStreamIdentity): List<PairedStreamHost> = pairingWrite.withLock {
        store.pairedStreamHosts(me.fingerprint).also(hosts::knowPaired)
    }
    private val pairingWrite = Mutex()

    private suspend fun keep(next: List<PairedStreamHost>, me: GameStreamIdentity) {
        pairingWrite.withLock {
            paired = next
            store.setPairedStreamHosts(me.fingerprint, next)
            hosts.knowPaired(next)
        }
        val keys = next.map { it.key }.toSet()
        withContext(Dispatchers.Main.immediate) { shell().setPairedHosts(keys) }
    }

    /**
     * A paired computer listed [apps]: they replace what it listed before. The first
     * list since start also means it answers, so art it could not give before is asked again.
     */
    private suspend fun listed(host: PairedStreamHost, apps: List<HostApp>) {
        val changed = changing.withLock {
            // Forgotten while it was asked.
            if (paired.none { it.key == host.key }) return
            val mine = apps.mapNotNull { moonlightApp(hostUuid = host.uuid, appId = it.id, label = it.title) }
            val next = relistStreamApps(store.listedStreamApps(), host.key, mine, paired.map { it.key }.toSet())
            next.save?.let(store::setListedStreamApps)
            library()?.replaceListed(next.shown)
            next.save != null
        }
        if (listedOnce.add(host.key) || changed) withContext(Dispatchers.Main.immediate) { refreshArt(host.key) }
        refreshShelf(host.key)
    }

    private fun moonlightInstalled(): Boolean = try {
        context.packageManager.getPackageInfo(MoonlightPlayer.OFFICIAL_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}

/** The saved apps of the computers in [pairedKeys], the ones the library lists. */
internal fun pairedStreamApps(saved: List<MoonlightApp>, pairedKeys: Set<String>): List<MoonlightApp> =
    saved.filter { it.hostUuid.lowercase(Locale.ROOT) in pairedKeys }

/** What a paired computer's app list changes: [save] is null when the saved list stays as it is. */
internal data class RelistedStreamApps(val save: List<MoonlightApp>?, val shown: List<MoonlightApp>)

/**
 * The computer [hostKey] listed [mine]: they replace its saved apps. [RelistedStreamApps.shown] is
 * for the library every time, even when nothing saved changed. The library starts with only the
 * computers still paired, so one paired again after its key was lost (a reinstall, data moved to
 * a new system) lists the very apps that are still saved, and they must show then.
 */
internal fun relistStreamApps(
    saved: List<MoonlightApp>,
    hostKey: String,
    mine: List<MoonlightApp>,
    pairedKeys: Set<String>,
): RelistedStreamApps {
    val all = saved.filter { it.hostUuid.lowercase(Locale.ROOT) != hostKey } + mine
    return RelistedStreamApps(save = all.takeIf { it != saved }, shown = pairedStreamApps(all, pairedKeys))
}

/** How long a plugin's computer list may spend confirming addresses before using saved ones. */
private const val BROKER_LOCATE_BUDGET_MS = 2_000L
