package app.foldcade.host

import app.foldcade.api.plugin.BoundCredentialAccess
import app.foldcade.api.plugin.CredentialStore
import app.foldcade.api.plugin.DeviceCodeChallenge
import app.foldcade.api.plugin.DeviceCodePoll
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameIdentityPlayer
import app.foldcade.api.plugin.GameActivity
import app.foldcade.api.plugin.GameAchievements
import app.foldcade.api.plugin.GameDetails
import app.foldcade.api.plugin.GameMeta
import app.foldcade.api.plugin.GamePage
import app.foldcade.api.plugin.GameQuery
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.LibraryBackend
import app.foldcade.api.plugin.LibraryInstance
import app.foldcade.api.plugin.ListedPlatform
import app.foldcade.api.plugin.MetadataProvider
import app.foldcade.api.plugin.ObservedSaves
import app.foldcade.api.plugin.PLUGIN_API_MINOR
import app.foldcade.api.plugin.PLUGIN_API_VERSION
import app.foldcade.api.plugin.Placement
import app.foldcade.api.plugin.Platform
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.RomFileIdentity
import app.foldcade.api.plugin.SaveConflict
import app.foldcade.api.plugin.SaveConflictChoice
import app.foldcade.api.plugin.SaveSet
import app.foldcade.api.plugin.Setup
import app.foldcade.api.plugin.SyncResult
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.ServiceLoader
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * An installed app launch.
 * [needsSaveFolder] is false. The shell must not refuse the launch because a save directory is missing.
 */
data class InstalledAppLaunch(
    val sessionId: String,
    val needsSaveFolder: Boolean = false,
)

/** Binary name of the built-in RomM entry. Resolved on the host class loader, then compared by identity. */
private const val BUNDLED_ROMM_ENTRY = "app.foldcade.plugins.romm.RommEntry"

/** `romm` and `romm.metadata`. The built-in entry's slot ids. */
private val RESERVED_ROMM_IDS = setOf("romm", "romm.metadata")

/**
 * Loads plugins and calls library I/O and metadata fetch off [io].
 * Those calls are suspending. This type does not block the caller.
 * [cachedMetadata] stays synchronous because [MetadataProvider.cached] is already in memory.
 * [load] reads the class loader on [io], off the main thread.
 * Register from one thread before calling the suspending methods.
 * [load] records a bad plugin in [rejected]. It does not throw, except [VirtualMachineError].
 * List and map readers never walk the collections [load] mutates. They see one
 * immutable snapshot, published when [load] returns. [register] publishes when
 * it returns, except while [load] is still running.
 *
 * [credentials] is required. The Android app passes its encrypted store.
 * JVM tests pass [app.foldcade.api.plugin.MemoryCredentialStore]. There is no in-memory default.
 */
class PluginHost(
    private val io: CoroutineDispatcher,
    private val credentials: CredentialStore,
) {
    private val platforms = linkedMapOf<String, Platform>()
    private val definitions = mutableListOf<Platform>()
    private val players = linkedMapOf<String, Player>()
    private val libraries = linkedMapOf<String, LibraryBackend>()
    private val libraryTypes = linkedMapOf<String, PluginEntry>()
    private val configuredText = ConcurrentHashMap<String, Map<String, String>>()
    private val metadataProviders = linkedMapOf<String, MetadataProvider>()
    private val platformNames = mutableListOf<Pair<String, String>>()
    private val playerPlatformIds = linkedMapOf<String, String>()
    private val rejectedPlugins = mutableListOf<RejectedPlugin>()

    /** Replaced in one write. Readers use this, not the maps above. */
    @Volatile
    private var catalog = PublishedCatalog()

    /**
     * True while [load] is registering. The snapshot waits until [load] returns.
     * [loadHere] does not suspend, and it calls [register] on that same thread.
     * A [register] from outside [load] runs only before [load], on one thread.
     * This flag is not `@Volatile` because no other thread reads or writes it.
     */
    private var holdSnapshot = false

    /** Plugins [load] skipped, in the order they failed. For the UI. */
    val rejected: List<RejectedPlugin> get() = catalog.rejected

    /**
     * Validates [entry], then stores every slot it contributes.
     * A failure stores nothing from this entry.
     *
     * Credential scope is every slot id this entry registered.
     * `romm` and `romm.metadata` stay with the built-in RomM entry, so a
     * third-party entry cannot register them first and take that scope.
     */
    fun register(entry: PluginEntry) {
        if (entry.apiVersion != PLUGIN_API_VERSION) {
            error("Plugin API major ${entry.apiVersion} is incompatible with $PLUGIN_API_VERSION")
        }
        if (entry.apiMinor > PLUGIN_API_MINOR) {
            error("Plugin API minor ${entry.apiMinor} is newer than $PLUGIN_API_MINOR")
        }
        val stagedPlatforms = novelPlatforms(entry.platforms.toList())
        val stagedPlayers = entry.players.toList()
        val stagedLibraries = entry.libraries.toList()
        val stagedMetadata = entry.metadataProviders.toList()
        val stagedPlayerPlatforms = linkedMapOf<String, String>()
        for (player in stagedPlayers) {
            stagedPlayerPlatforms[player.id] = player.platformId
        }
        val names = planPlatformNames(stagedPlatforms, platformNames)
        planIds("player", stagedPlayers.map { it.id }, players.keys)
        refuseLibraryIds(stagedLibraries)
        planIds("library", stagedLibraries.map { it.instanceId }, libraries.keys)
        planIds("library type", stagedLibraries.map { it.id }, libraryTypes.keys)
        planIds("metadata", stagedMetadata.map { it.id }, metadataProviders.keys)
        val ids = buildSet {
            addAll(stagedPlatforms.map { it.id })
            addAll(stagedPlayers.map { it.id })
            addAll(stagedLibraries.map { it.id })
            addAll(stagedMetadata.map { it.id })
        }
        refuseReserved(entry, ids)
        val storedDefinitions = stagedPlatforms.map { it.stored() }
        entry.bind(BoundCredentialAccess(ids, credentials))
        platformNames.addAll(names)
        playerPlatformIds.putAll(stagedPlayerPlatforms)
        definitions.addAll(storedDefinitions)
        stagedPlatforms.forEach { platforms[it.id] = it }
        stagedPlayers.forEach { players[it.id] = it }
        stagedLibraries.forEach { library ->
            libraries[library.instanceId] = library
            libraryTypes[library.id] = entry
        }
        stagedLibraries.forEach(::listenTo)
        stagedMetadata.forEach { metadataProviders[it.id] = it }
        if (!holdSnapshot) publish()
    }

    /**
     * `romm` and `romm.metadata` belong to the built-in RomM entry.
     * Another entry cannot take them, even if it is registered first.
     * The exemption is that class object on this host's class loader.
     * A plugin loader can define a class with the same binary name. That
     * object is a different class, and it is refused.
     */
    private fun refuseReserved(entry: PluginEntry, ids: Set<String>) {
        if (entry.javaClass === bundledRommEntry()) return
        val taken = ids.filter { it in RESERVED_ROMM_IDS }
        if (taken.isNotEmpty()) error("Reserved plugin id: ${taken.joinToString()}")
    }

    private fun bundledRommEntry(): Class<*>? {
        val loader = PluginHost::class.java.classLoader ?: return null
        return try {
            Class.forName(BUNDLED_ROMM_ENTRY, false, loader)
        } catch (_: ClassNotFoundException) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    /**
     * Loads every [PluginEntry] advertised by [classLoader].
     * The caller supplies the loader. This is the path for a bundled jar and
     * for an out-of-tree jar. It does not discover or open an installed package.
     * Runs on [io], off the main thread.
     * One bad provider is recorded in [rejected] and does not stop the providers
     * that follow. This method does not throw, except [VirtualMachineError].
     * Cancellation still propagates.
     * The snapshot readers see is published once, after the providers that loaded
     * are stored and the ones that failed are recorded.
     */
    suspend fun load(classLoader: ClassLoader) {
        withContext(io) {
            loadHere(classLoader)
        }
    }

    private fun loadHere(classLoader: ClassLoader) {
        holdSnapshot = true
        try {
            loadProviders(classLoader)
        } finally {
            holdSnapshot = false
            publish()
        }
    }

    private fun loadProviders(classLoader: ClassLoader) {
        val providers = try {
            ServiceLoader.load(PluginEntry::class.java, classLoader).iterator()
        } catch (failure: Throwable) {
            rethrowVirtualMachineError(failure)
            reject(plugin = null, failure)
            return
        }
        var lastLoaderFailure: String? = null
        var loaderFailureRun = 0
        while (true) {
            val entry = try {
                if (!providers.hasNext()) break
                providers.next()
            } catch (failure: Throwable) {
                rethrowVirtualMachineError(failure)
                val reason = failure.message ?: failure.javaClass.name
                reject(plugin = null, failure)
                if (reason == lastLoaderFailure) {
                    loaderFailureRun++
                    if (loaderFailureRun >= 2) break
                } else {
                    lastLoaderFailure = reason
                    loaderFailureRun = 0
                }
                continue
            }
            lastLoaderFailure = null
            loaderFailureRun = 0
            try {
                register(entry)
            } catch (failure: Throwable) {
                rethrowVirtualMachineError(failure)
                reject(plugin = entry.javaClass.name, failure)
            }
        }
    }

    /**
     * Resolves [id] as a canonical platform id or an alias, ignoring case.
     * The match uses names stored at registration. It does not call platform getters again.
     */
    fun platform(id: String): Platform? {
        val current = catalog
        val canonical = storedPlatformId(current.platformNames, id) ?: return null
        return current.platforms[canonical]
    }

    /**
     * Platform definitions stored at registration, in that order.
     * Aliases are the ones declared then. This does not call a plugin.
     * The list is the snapshot from the last [register] or [load].
     */
    fun platformDefinitions(): List<Platform> = catalog.definitions

    fun player(id: String): Player? = catalog.players[id]

    /**
     * Installed Android apps and games start here.
     * The shell then places the app on the top or bottom panel.
     * This does not call [prepareLaunch] and does not read a save folder.
     * [InstalledAppLaunch.needsSaveFolder] stays false, so a missing save folder never blocks the launch.
     * Play-session recording watches that same placement. There is no second launch path.
     */
    fun openInstalledApp(packageName: String): InstalledAppLaunch =
        InstalledAppLaunch(sessionId = "android:$packageName")

    /** Package ids declared by registered players. Apps hides these until the user shows one. */
    fun playerPackageNames(): Set<String> =
        catalog.players.values.flatMap { it.packageNames }.filter { it.isNotBlank() }.toSet()

    /**
     * Players stored for [platformId] or one of its aliases.
     * The platform match uses names stored at registration.
     */
    fun playersFor(platformId: String): List<Player> {
        val current = catalog
        val canonical = storedPlatformId(current.platformNames, platformId) ?: return emptyList()
        return current.players.mapNotNull { (id, player) ->
            if (current.playerPlatformIds[id] == canonical) player else null
        }
    }

    /** The same optional, cached file metadata used for player claims, with plugin failures isolated. */
    fun fileIdentities(game: Game): List<RomFileIdentity> {
        val library = catalog.libraries[game.backendId] ?: return emptyList()
        return claimResult(library.instanceId) { library.romFileIdentities(game) }.orEmpty().ifEmpty {
            // Plugin API minor 30 exposed original filenames only alongside cached hashes.
            claimResult(library.instanceId) { library.romFileHashes(game) }.orEmpty().map { RomFileIdentity(it.fileName) }
        }
    }

    /** Installed candidates outside a game's platform may claim it using its library's cached hashes. */
    fun playersClaiming(game: Game, eligible: (Player) -> Boolean): List<Player> {
        val current = catalog
        val library = current.libraries[game.backendId] ?: return emptyList()
        val candidates = current.players.values.filter(eligible)
        if (candidates.isEmpty()) return emptyList()
        val hashes = claimResult(library.instanceId) { library.romFileHashes(game) }.orEmpty()
        val hasDigest = hashes.any { it.sha1 != null || it.md5 != null || it.crc != null }
        val identities by lazy { claimResult(library.instanceId) { library.romFileIdentities(game) }.orEmpty() }
        return candidates.filter { player ->
            claimResult(player.id) {
                if (player is GameIdentityPlayer) player.playsGame(game, hashes, identities)
                else hasDigest && player.playsGame(game, hashes)
            } == true
        }
    }

    /** Library ids stored at registration, from the published snapshot. This does not call a plugin. */
    fun libraryIds(): List<String> = catalog.libraries.keys.toList()

    /**
     * Hears every library's [GameActivity] with the library's id, on whatever
     * thread the library reports from. Set it any time: a report reads it then.
     */
    @Volatile
    var activityListener: ((libraryId: String, remoteKey: String, activity: GameActivity) -> Unit)? = null

    /** A library that cannot take the listener still lists and launches; it just shows no progress. */
    private fun listenTo(library: LibraryBackend) {
        try {
            library.observeActivity { remoteKey, activity ->
                activityListener?.invoke(library.instanceId, remoteKey, activity)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Unit
        }
    }

    /** Player ids stored at registration, from the published snapshot. This does not call a plugin. */
    fun playerIds(): List<String> = catalog.players.keys.toList()

    /** Metadata provider ids in registration order, from the published snapshot. This does not call a plugin. */
    fun metadataIds(): List<String> = catalog.metadataProviders.keys.toList()

    /**
     * The library's display name, through the same guard as a suspending call.
     * A plugin failure is [PluginCallException] or [PluginException].
     */
    fun libraryLabel(id: String): String {
        val library = requireLibrary(id)
        return callPlugin(id) { library.displayName }
    }

    fun library(id: String): LibraryBackend? = catalog.libraries[id]

    fun metadata(id: String): MetadataProvider? = catalog.metadataProviders[id]

    /** Already loaded. Not a fetch, and not moved onto [io]. */
    fun cachedMetadata(providerId: String, game: Game): GameMeta? {
        val provider = requireMetadata(providerId)
        return callPlugin(providerId) { provider.cached(game) }
    }

    /** Already loaded facts. No I/O, and not moved onto [io]. */
    fun cachedDetails(providerId: String, game: Game): GameDetails? {
        val provider = requireMetadata(providerId)
        return callPlugin(providerId) { provider.cachedDetails(game) }
    }

    /** Builds the intent. A plugin failure is [PluginCallException] or [PluginException]. */
    fun launchIntent(playerId: String, request: LaunchRequest): PlayerIntent {
        val player = requirePlayer(playerId)
        return callPlugin(playerId) { player.launchIntent(request) }
    }

    /**
     * Passes [values] to the library. Remembered text is applied again before
     * [connect] and [beginDeviceCode], including after a restart.
     * Editing an origin calls this again and then [connect].
     */
    fun configure(instanceId: String, values: Map<String, String>, remember: Boolean = true) {
        val library = requireLibrary(instanceId)
        if (remember) configuredText[instanceId] = values
        callPlugin(instanceId) { library.configure(values) }
    }

    fun setup(libraryId: String): List<Setup> {
        val library = requireLibrary(libraryId)
        return callPlugin(libraryId) { library.setup() }
    }

    /**
     * Opens another copy of the type [typeId]. The id is [typeId] plus `#` and a number, starting at 2.
     * The default copy keeps [typeId] itself and is not renamed.
     */
    fun addInstance(typeId: String): LibraryBackend =
        openInstance(LibraryInstance(mintInstanceId(typeId, libraries.keys.toSet()), typeId))

    /**
     * Opens the copy [instance] on the entry that registered [LibraryInstance.typeId].
     * A result whose id or instance id does not match is not stored.
     */
    fun openInstance(instance: LibraryInstance): LibraryBackend {
        if ('#' in instance.typeId || ':' in instance.typeId) {
            error("library type id ${instance.typeId} contains a reserved character")
        }
        if ('#' !in instance.instanceId || ':' in instance.instanceId) {
            error("instance id ${instance.instanceId} is not a host id")
        }
        val entry = libraryTypes[instance.typeId] ?: error("No library registered with type ${instance.typeId}")
        if (instance.instanceId in libraries) error("library id ${instance.instanceId} is already registered")
        val opened = entry.openLibrary(instance) ?: error("Plugin did not open ${instance.instanceId}")
        if (opened.id != instance.typeId || opened.instanceId != instance.instanceId) {
            error("Opened library does not match ${instance.typeId} / ${instance.instanceId}")
        }
        libraries[opened.instanceId] = opened
        listenTo(opened)
        if (!holdSnapshot) publish()
        return opened
    }

    suspend fun beginDeviceCode(libraryId: String): DeviceCodeChallenge {
        val library = requireLibrary(libraryId)
        val text = configuredText[libraryId]
        return offMain(libraryId) {
            if (text != null) library.configure(text)
            library.beginDeviceCode()
        }
    }

    suspend fun pollDeviceCode(libraryId: String, deviceCode: String): DeviceCodePoll {
        val library = requireLibrary(libraryId)
        return offMain(libraryId) { library.pollDeviceCode(deviceCode) }
    }

    suspend fun connect(libraryId: String) {
        val library = requireLibrary(libraryId)
        val text = configuredText[libraryId]
        offMain(libraryId) {
            if (text != null) library.configure(text)
            library.connect()
        }
    }

    suspend fun disconnect(libraryId: String) {
        val library = requireLibrary(libraryId)
        offMain(libraryId) { library.disconnect() }
    }

    suspend fun listPlatforms(libraryId: String): List<ListedPlatform> {
        val library = requireLibrary(libraryId)
        return offMain(libraryId) { library.listPlatforms() }
    }

    suspend fun listGames(libraryId: String, platformId: String, query: GameQuery): GamePage {
        val library = requireLibrary(libraryId)
        return offMain(libraryId) { library.listGames(platformId, query) }
    }

    suspend fun ensureLocal(libraryId: String, game: Game): LaunchTarget {
        val library = requireLibrary(libraryId)
        return offMain(libraryId) { library.ensureLocal(game) }
    }

    suspend fun removeLocal(libraryId: String, game: Game) {
        val library = requireLibrary(libraryId)
        offMain(libraryId) { library.removeLocal(game) }
    }

    suspend fun saves(libraryId: String, game: Game): SaveSet {
        val library = requireLibrary(libraryId)
        return offMain(libraryId) { library.saves(game) }
    }

    suspend fun prepareLaunch(libraryId: String, game: Game, player: Player): Placement {
        val library = requireLibrary(libraryId)
        return offMain(libraryId) { library.prepareLaunch(game, player) }
    }

    /** [game]'s saves for a launch of another library's copy at [target]. Nothing is fetched. */
    suspend fun prepareSaves(libraryId: String, game: Game, player: Player, target: LaunchTarget): Placement {
        val library = requireLibrary(libraryId)
        return offMain(libraryId) { library.prepareSaves(game, player, target) }
    }

    /**
     * The file [game] opens as, off the main thread. Null when the library does not
     * know it or fails, so one game the library cannot name never fails a listing.
     */
    suspend fun fileName(libraryId: String, game: Game): String? {
        val library = catalog.libraries[libraryId] ?: return null
        return try {
            offMain(libraryId) { library.fileName(game) }?.takeIf { it.isNotBlank() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    suspend fun reconcile(
        libraryId: String,
        game: Game,
        player: Player,
        observed: ObservedSaves,
    ): SyncResult {
        val library = requireLibrary(libraryId)
        return offMain(libraryId) { library.reconcile(game, player, observed) }
    }

    /** Locally held progress waiting for this library's server. */
    suspend fun unsyncedSaves(libraryId: String): Set<String> =
        offMain(libraryId) { requireLibrary(libraryId).unsyncedSaves() }

    suspend fun serverSaves(libraryId: String, game: Game, player: Player? = null): List<app.foldcade.api.plugin.ServerSave> =
        offMain(libraryId) { requireLibrary(libraryId).serverSaves(game, player) }

    suspend fun serverSaveBackups(libraryId: String, game: Game): Set<String> =
        offMain(libraryId) { requireLibrary(libraryId).serverSaveBackups(game) }

    suspend fun serverSaveOrigins(libraryId: String, game: Game): Map<String, app.foldcade.api.plugin.ServerSaveOrigin> =
        offMain(libraryId) { requireLibrary(libraryId).serverSaveOrigins(game) }

    suspend fun serverSaveListing(libraryId: String, game: Game, player: Player? = null): app.foldcade.api.plugin.ServerSaveListing =
        offMain(libraryId) { requireLibrary(libraryId).serverSaveListing(game, player) }

    suspend fun deleteServerSave(libraryId: String, game: Game, saveId: String, player: Player? = null) =
        offMain(libraryId) { requireLibrary(libraryId).deleteServerSave(game, saveId, player) }

    suspend fun cleanUpServerSaves(libraryId: String, game: Game, saveIds: List<String>, player: Player? = null): List<String> =
        offMain(libraryId) { requireLibrary(libraryId).cleanUpServerSaves(game, saveIds, player) }

    suspend fun syncServerSaves(libraryId: String, game: Game, player: Player? = null): SyncResult =
        offMain(libraryId) { requireLibrary(libraryId).syncServerSaves(game, player) }

    suspend fun playServerSave(libraryId: String, game: Game, player: Player, saveId: String, beforeCommit: () -> Unit = {}): List<app.foldcade.api.plugin.PlacedSave> =
        offMain(libraryId) { requireLibrary(libraryId).playServerSave(game, player, saveId, beforeCommit) }

    suspend fun copyServerSave(libraryId: String, game: Game, saveId: String, toSlot: String, toEmulator: String?, player: Player? = null, beforeCommit: () -> Unit = {}): List<app.foldcade.api.plugin.PlacedSave> =
        offMain(libraryId) { requireLibrary(libraryId).copyServerSave(game, saveId, toSlot, toEmulator, player, beforeCommit) }

    suspend fun pendingSaveConflicts(): List<SaveConflict> {
        val found = mutableListOf<SaveConflict>()
        for (id in libraryIds()) {
            try {
                found += offMain(id) { requireLibrary(id).pendingSaveConflicts() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Unit
            }
        }
        return found
    }

    suspend fun resolveSaveConflict(libraryId: String, id: String, choice: SaveConflictChoice) {
        offMain(libraryId) { requireLibrary(libraryId).resolveSaveConflict(id, choice) }
    }

    suspend fun reopenDeferredSaveConflicts() {
        for (id in libraryIds()) {
            try {
                offMain(id) { requireLibrary(id).reopenDeferredSaveConflicts() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Unit
            }
        }
    }

    fun addSaveConflictListener(listener: () -> Unit): AutoCloseable {
        val handles = libraries.values.map { it.addSaveConflictListener(listener) }
        return AutoCloseable { handles.forEach { it.close() } }
    }

    suspend fun fetchMetadata(providerId: String, game: Game): GameMeta? {
        val provider = requireMetadata(providerId)
        return offMain(providerId) { provider.fetch(game) }
    }

    /** The provider's facts for [game], off the main thread. Null when it has none. */
    suspend fun fetchDetails(providerId: String, game: Game): GameDetails? {
        val provider = requireMetadata(providerId)
        return offMain(providerId) { provider.details(game) }
    }

    /** The provider's achievements for [game], off the main thread. Null when it has none. */
    suspend fun fetchAchievements(providerId: String, game: Game): GameAchievements? {
        val provider = requireMetadata(providerId)
        return offMain(providerId) { provider.achievements(game) }
    }

    private suspend fun <T> offMain(pluginId: String, block: suspend () -> T): T =
        callPlugin(pluginId) { withContext(io) { block() } }

    private fun requireLibrary(id: String): LibraryBackend =
        catalog.libraries[id] ?: error("No library registered with id $id")

    private fun requireMetadata(id: String): MetadataProvider =
        catalog.metadataProviders[id] ?: error("No metadata provider registered with id $id")

    private fun requirePlayer(id: String): Player =
        catalog.players[id] ?: error("No player registered with id $id")

    private fun publish() {
        catalog = PublishedCatalog(
            platforms = platforms.frozenMap(),
            definitions = definitions.frozenList(),
            players = players.frozenMap(),
            libraries = libraries.frozenMap(),
            metadataProviders = metadataProviders.frozenMap(),
            platformNames = platformNames.frozenList(),
            playerPlatformIds = playerPlatformIds.frozenMap(),
            rejected = rejectedPlugins.frozenList(),
        )
    }

    private fun reject(plugin: String?, failure: Throwable) {
        rejectedPlugins += RejectedPlugin(
            plugin = plugin ?: "unknown",
            reason = failure.message ?: failure.javaClass.name,
        )
    }

    private fun storedPlatformId(names: List<Pair<String, String>>, idOrAlias: String): String? =
        names.firstOrNull { it.first.equals(idOrAlias, ignoreCase = true) }?.second

    /**
     * Platforms this entry still needs to store.
     * A platform already stored with the same id, name, extensions, and aliases
     * is the same declaration. The entry's other slots still register.
     * A different declaration keeps the collision check in [planPlatformNames].
     */
    private fun novelPlatforms(incoming: List<Platform>): List<Platform> {
        val novel = ArrayList<Platform>(incoming.size)
        for (platform in incoming) {
            val existing = platforms[platform.id]
            if (existing != null && samePlatform(existing, platform)) continue
            novel += platform
        }
        return novel
    }

}

/** One consistent view of the host. Replaced whole, never edited. */
private class PublishedCatalog(
    val platforms: Map<String, Platform> = emptyMap(),
    val definitions: List<Platform> = emptyList(),
    val players: Map<String, Player> = emptyMap(),
    val libraries: Map<String, LibraryBackend> = emptyMap(),
    val metadataProviders: Map<String, MetadataProvider> = emptyMap(),
    val platformNames: List<Pair<String, String>> = emptyList(),
    val playerPlatformIds: Map<String, String> = emptyMap(),
    val rejected: List<RejectedPlugin> = emptyList(),
)

private fun <K, V> Map<K, V>.frozenMap(): Map<K, V> =
    Collections.unmodifiableMap(java.util.LinkedHashMap(this))

private fun <T> Collection<T>.frozenList(): List<T> =
    Collections.unmodifiableList(java.util.ArrayList(this))

/**
 * A plugin [PluginHost.load] did not store.
 * [plugin] is the entry class name when the host has one.
 */
data class RejectedPlugin(
    val plugin: String,
    val reason: String,
)

/**
 * A plugin call failed with something other than [PluginException] or cancellation.
 * [pluginId] is the library, metadata provider, or player the host called.
 */
class PluginCallException(
    val pluginId: String,
    cause: Throwable,
) : Exception("Plugin $pluginId failed", cause)

private inline fun <T> callPlugin(pluginId: String, block: () -> T): T =
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (plugin: PluginException) {
        throw plugin
    } catch (failure: Throwable) {
        rethrowVirtualMachineError(failure)
        throw PluginCallException(pluginId, failure)
    }

/** Optional claims cannot prevent a game from opening in its usual player. */
private inline fun <T> claimResult(pluginId: String, block: () -> T): T? =
    try {
        callPlugin(pluginId, block)
    } catch (_: PluginException) {
        null
    } catch (_: PluginCallException) {
        null
    }

private fun rethrowVirtualMachineError(failure: Throwable) {
    var current: Throwable? = failure
    val seen = HashSet<Throwable>()
    while (current != null && seen.add(current)) {
        if (current is VirtualMachineError) throw current
        current = current.cause
    }
}

private fun Platform.stored() = DefinedPlatform(
    id = id,
    displayName = displayName,
    extensions = extensions.toSet(),
    aliases = aliases.toSet(),
)

private class DefinedPlatform(
    override val id: String,
    override val displayName: String,
    override val extensions: Set<String>,
    override val aliases: Set<String>,
) : Platform

private fun samePlatform(stored: Platform, incoming: Platform): Boolean =
    stored.id == incoming.id &&
        stored.displayName == incoming.displayName &&
        stored.extensions == incoming.extensions &&
        stored.aliases == incoming.aliases

private fun planPlatformNames(
    incoming: List<Platform>,
    already: List<Pair<String, String>>,
): List<Pair<String, String>> {
    val pending = mutableListOf<Pair<String, String>>()
    for (platform in incoming) {
        val names = ArrayList<String>(1 + platform.aliases.size)
        names.add(platform.id)
        names.addAll(platform.aliases)
        for (index in names.indices) {
            val name = names[index]
            val repeated = names.subList(0, index).any { it.equals(name, ignoreCase = true) }
            if (repeated) error("Platform ${platform.id} repeats $name")
            val owner = (already + pending).firstOrNull { it.first.equals(name, ignoreCase = true) }
            if (owner != null) error("Platform $name collides with ${owner.second}")
        }
        names.forEach { pending.add(it to platform.id) }
    }
    return pending
}

private fun refuseLibraryIds(incoming: List<LibraryBackend>) {
    for (library in incoming) {
        if ('#' in library.id || ':' in library.id) {
            error("library type id ${library.id} contains a reserved character")
        }
        if ('#' in library.instanceId) error("instance id ${library.instanceId} is reserved for the host")
        if (':' in library.instanceId) error("instance id ${library.instanceId} contains ':'")
    }
}

/** `shelf#2`, then `shelf#3`. [typeId] itself stays the default copy. */
fun mintInstanceId(typeId: String, taken: Set<String>): String {
    require('#' !in typeId && ':' !in typeId) { "library type id $typeId contains a reserved character" }
    var n = 2
    while ("$typeId#$n" in taken) n++
    return "$typeId#$n"
}

private fun planIds(slot: String, incoming: List<String>, already: Set<String>) {
    val seen = HashSet<String>()
    for (id in incoming) {
        if (!seen.add(id) || id in already) error("$slot id $id is already registered")
    }
}
