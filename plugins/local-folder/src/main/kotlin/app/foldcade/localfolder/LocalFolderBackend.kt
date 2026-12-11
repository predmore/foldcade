package app.foldcade.localfolder

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GamePage
import app.foldcade.api.plugin.GameQuery
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.LibraryBackend
import app.foldcade.api.plugin.ListedPlatform
import app.foldcade.api.plugin.ObservedSaves
import app.foldcade.api.plugin.Placement
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.RomFileHashes
import app.foldcade.api.plugin.RomFileIdentity
import app.foldcade.api.plugin.SaveSet
import app.foldcade.api.plugin.SaveSlot
import app.foldcade.api.plugin.SyncOutcome
import app.foldcade.api.plugin.SyncResult
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A completed unchanged scan is still an answer from a reconnected library. */
enum class FolderRescan { NotScanned, Unchanged, Changed }

/** An in-place rename whose new location is known even if its verification fails. */
class LocalRemovalHold(val ready: () -> Boolean, val restore: () -> Boolean, val delete: () -> Boolean)

data class LocalRemoval(val removed: List<String>, val leftovers: Leftovers? = null) {
    enum class Leftovers { Rollback, Cleanup }
}

/**
 * Local-folder [LibraryBackend]. Games come from one cached [scanFolderTree].
 * Later pages read that cache. They do not walk the tree again.
 *
 * Platform ids are the canonical ids the scan already stored, such as
 * `nintendo-3ds`. Alias resolution stays on the plugin API. This type does
 * not match `3ds` or `n3ds` itself, and it is not a metadata provider.
 *
 * [Game.remoteKey] is the document URI. Cancellation is the calling
 * coroutine. This type does not read a filesystem path.
 *
 * Saves stay in memory for this process. A rescan does not drop them, and
 * save sync never writes into the folder. [prepareLaunch] does not place save
 * files. When a different player changes a slot's hash, the displaced save
 * is kept once, at `slot.kept`. The next conflict replaces that copy.
 */
class LocalFolderBackend(
    root: FolderEntry? = null,
    childrenOf: ((FolderEntry) -> List<FolderEntry>)? = null,
) : LibraryBackend {
    override val id: String = ID
    override val displayName: String = DISPLAY_NAME

    private val generation = AtomicInteger()
    private val binding = AtomicReference<Binding?>(null)

    @Volatile
    private var stored: StoredScan? = null

    init {
        if (root != null && childrenOf != null) {
            bindTree(root, childrenOf)
        }
    }

    /**
     * Document tree to scan. Call this before [connect].
     * Replaces the tree and retires the published scan. Unchanged ROMs can reuse their digests.
     * A scan that started on the previous tree does not publish after this returns.
     * The generation is the check. This method does not take [gate].
     */
    fun bindTree(root: FolderEntry, childrenOf: (FolderEntry) -> List<FolderEntry>) =
        bindTree(root, childrenOf, openRom = null)

    /** [openRom] opens a document URI for the scan; the backend closes each stream. */
    fun bindTree(
        root: FolderEntry,
        childrenOf: (FolderEntry) -> List<FolderEntry>,
        openRom: ((String) -> InputStream?)?,
    ) = bindTree(root, childrenOf, openRom, probePlatforms = null)

    fun bindTree(
        root: FolderEntry,
        childrenOf: (FolderEntry) -> List<FolderEntry>,
        openRom: ((String) -> InputStream?)?,
        probePlatforms: Set<String>?,
    ) {
        val ticket = generation.incrementAndGet()
        val normalized = probePlatforms?.let { platforms ->
            PlatformCatalog.specs.filter { it.platform.id in platforms || it.aliases.any(platforms::contains) }
                .mapTo(mutableSetOf()) { it.platform.id }
        }
        val next = Binding(ticket, root, childrenOf, openRom, normalized)
        while (true) {
            val current = binding.get()
            if (current != null && current.generation > ticket) return
            if (binding.compareAndSet(current, next)) return
        }
    }

    /** The `.steam` files the last finished scan found. Empty before one has run. */
    fun steamShortcuts(): List<SteamShortcut> = mediaScan()?.steamShortcuts.orEmpty()

    /**
     * Walks the bound tree again and publishes the result when it differs from
     * the cached scan. Pages keep reading the cached scan until then. An unchanged
     * completed scan is distinct from a missing or superseded one.
     */
    suspend fun rescan(): FolderRescan {
        val current = binding.get() ?: return FolderRescan.NotScanned
        val before = publishedSnapshot() ?: return FolderRescan.NotScanned
        val updated = snapshotOf(current, before)
        return gate.withLock {
            if (publishedSnapshot() !== before) return@withLock FolderRescan.NotScanned
            if (updated.scan == before.scan && updated.hashes == before.hashes) return@withLock FolderRescan.Unchanged
            publish(updated)
            if (publishedSnapshot() === updated) FolderRescan.Changed else FolderRescan.NotScanned
        }
    }

    /** The finished scan's media locations. Reading these never starts another tree walk. */
    fun mediaScan(): FolderScan? = publishedSnapshot()?.scan

    private val gate = Mutex()
    private val remembered = HashMap<String, Map<String, RememberedSave>>()

    override suspend fun connect() {
        val current = binding.get() ?: throw PluginException.Unavailable("Choose a folder.")
        val before = publishedSnapshot()
        val updated = snapshotOf(current, stored)
        gate.withLock {
            if (publishedSnapshot() === before) publish(updated)
        }
    }

    override suspend fun disconnect() {
        coroutineContext.ensureActive()
        gate.withLock { stored = null }
    }

    override suspend fun listPlatforms(): List<ListedPlatform> {
        val scan = load()
        return scan.platforms.map { platform ->
            ListedPlatform(platformId = platform.id, displayName = platform.name)
        }
    }

    override suspend fun listGames(platformId: String, query: GameQuery): GamePage {
        val scan = load()
        return page(scan, platformId, query)
    }

    override fun romFileHashes(game: Game): List<RomFileHashes> =
        if (game.backendId == id) listOfNotNull(publishedSnapshot()?.hashes?.get(game.remoteKey)?.hashes)
        else emptyList()

    override fun romFileIdentities(game: Game): List<RomFileIdentity> {
        if (game.backendId != id) return emptyList()
        val snapshot = publishedSnapshot() ?: return emptyList()
        val identity = snapshot.hashes[game.remoteKey]?.identity
            ?: snapshot.byUri[game.remoteKey]?.let { RomFileIdentity(it.fileName) }
        return listOfNotNull(identity)
    }

    override suspend fun ensureLocal(game: Game): LaunchTarget {
        val found = requireGame(game)
        return LaunchTarget.ContentUri(uri = found.documentUri)
    }

    override suspend fun saves(game: Game): SaveSet {
        requireGame(game)
        val slots = gate.withLock {
            remembered[game.remoteKey].orEmpty().values
                .sortedBy { it.slot }
                .map { SaveSlot(slot = it.slot, contentHash = it.contentHash, lastPlayerId = it.lastPlayerId) }
        }
        return SaveSet(ownerBackendId = id, slots = slots)
    }

    override suspend fun prepareLaunch(game: Game, player: Player): Placement {
        val found = requireGame(game)
        return Placement(
            target = LaunchTarget.ContentUri(uri = found.documentUri),
            savesToPlace = emptyList(),
            sync = SyncResult(SyncOutcome.Unchanged),
        )
    }

    override suspend fun reconcile(game: Game, player: Player, observed: ObservedSaves): SyncResult {
        requireGame(game)
        return gate.withLock {
            coroutineContext.ensureActive()
            val prior = remembered[game.remoteKey].orEmpty()
            val merged = mergeSaves(prior, observed)
            remembered[game.remoteKey] = merged.saves
            merged.result
        }
    }

    /**
     * A bundle is removed from the library only after every file has been moved aside. [commit] records,
     * in the host's own storage, that the hidden files are safe to delete. It runs once every file is hidden
     * and verified, before any is deleted; if it fails, every file gets its name back.
     */
    suspend fun removeFiles(
        game: Game,
        expected: List<String>,
        canDelete: (String) -> Boolean,
        hold: (String) -> LocalRemovalHold?,
        commit: () -> Boolean,
        delete: (String) -> Boolean,
    ): LocalRemoval {
        requireGame(game)
        val current = binding.get() ?: throw PluginException.Unavailable("Choose a folder.")
        val fresh = scanOf(current)
        val context = coroutineContext
        return gate.withLock {
            context.ensureActive()
            val files = fresh.removalFiles[game.remoteKey]
            if (binding.get() !== current || files == null || files != expected || !files.all(canDelete)) {
                throw PluginException.Unavailable("The game files changed or cannot be removed.")
            }
            if (files.size == 1) return@withLock LocalRemoval(files.filter { removalAttempt { delete(it) } == true })
            val held = ArrayList<Pair<String, LocalRemovalHold>>(files.size)
            var staged = false
            var restored = true
            try {
                // Move the entry point first, before its tracks and discs disappear.
                val allHeld = files.all { file ->
                    val moved = removalAttempt { hold(file) } ?: return@all false
                    held += file to moved
                    removalAttempt(moved.ready) == true
                }
                context.ensureActive()
                // Without the host's record, every hidden file is still the player's game.
                staged = allHeld && binding.get() === current && removalAttempt(commit) == true
            } finally {
                if (!staged) {
                    for ((_, moved) in held.asReversed()) {
                        if (removalAttempt(moved.restore) != true) restored = false
                    }
                }
            }
            if (!staged) return@withLock LocalRemoval(emptyList(), LocalRemoval.Leftovers.Rollback.takeUnless { restored })
            val removed = held.mapNotNull { (file, moved) -> file.takeIf { removalAttempt(moved.delete) == true } }
            LocalRemoval(removed, LocalRemoval.Leftovers.Cleanup.takeUnless { removed.size == files.size })
        }
    }

    private suspend fun load(): FolderScan {
        while (true) {
            coroutineContext.ensureActive()
            mediaScan()?.let { return it }
            val current = binding.get() ?: throw PluginException.Unavailable("Choose a folder.")
            val updated = snapshotOf(current, stored)
            val fresh = gate.withLock {
                val latest = binding.get()
                if (latest == null || latest.generation != current.generation) {
                    null
                } else {
                    mediaScan() ?: updated.scan.also { publish(updated) }
                }
            }
            if (fresh != null) return fresh
        }
    }

    private suspend fun snapshotOf(current: Binding, previous: StoredScan?): StoredScan {
        val scan = scanOf(current)
        val openRom = current.openRom ?: return StoredScan(current.generation, scan, emptyMap())
        val hashes = withContext(Dispatchers.IO) {
            val context = coroutineContext
            val buffer by lazy(LazyThreadSafetyMode.NONE) { ByteArray(64 * 1024) }
            buildMap {
                for (game in scan.games) {
                    context.ensureActive()
                    if (current.probePlatforms?.contains(game.platformId) == false) continue
                    if (!supportsRomIdentity(game.platformId, fileExtension(game.fileName))) continue
                    val uri = game.documentUri
                    val cached = previous?.hashes?.get(uri)?.takeIf { game.hasSameRomVersion(previous.byUri[uri]) }
                    val found = cached ?: readRomHashes(game, { openRom(uri) }, buffer, context::ensureActive)
                        ?: continue
                    put(uri, found)
                }
            }
        }
        return StoredScan(current.generation, scan, hashes)
    }

    private suspend fun scanOf(current: Binding): FolderScan {
        coroutineContext.ensureActive()
        val context = coroutineContext
        val scan = scanFolderTree(
            root = current.root,
            isCancelled = { !context.isActive },
            childrenOf = current.childrenOf,
        )
        if (scan.cancelled || !context.isActive) {
            throw CancellationException("Local folder scan was cancelled")
        }
        return scan
    }

    /** A scan of a previous tree can never become the current snapshot. */
    private fun publish(updated: StoredScan) {
        if (binding.get()?.generation == updated.generation) stored = updated
    }

    private fun publishedSnapshot(): StoredScan? {
        val snap = stored ?: return null
        return snap.takeIf { it.generation == binding.get()?.generation }
    }

    /**
     * The file's display name from the last scan. A game the scan does not hold
     * falls back to the name in its key, which a provider with opaque ids lacks.
     * An Xbox 360 folder game has none: every extracted game starts from a
     * `default.xex`, so that name would make different games one. Nor does a Wii U `.rpx`,
     * see [isWiiUSharedName], or a Switch 2 dump's `main.npdm`, see [isSwitch2DumpStart].
     */
    override suspend fun fileName(game: Game): String? {
        if (game.backendId != id) return null
        val name = publishedSnapshot()?.byUri?.get(game.remoteKey)?.displayName ?: fileNameOf(game.remoteKey)
        return name?.takeUnless { game.platformId == "xbox360" && isXbox360FolderGameFile(it) || isWiiUSharedName(game.platformId, it) ||
            isSwitch2DumpStart(game.platformId, it) }
    }

    /**
     * Display name of the directory that contains [remoteKey].
     * Empty when this library has no published scan, or the file has no directory.
     * The shell uses it as the hero short text. It does not parse [remoteKey].
     */
    fun folderName(remoteKey: String): String {
        val scan = mediaScan() ?: return ""
        return scan.games.firstOrNull { it.documentUri == remoteKey }?.folderName.orEmpty()
    }

    private suspend fun requireGame(game: Game): FolderGame {
        if (game.backendId != id) {
            throw PluginException.NotFound("Game is not in this folder.")
        }
        val scan = load()
        return scan.games.firstOrNull { it.documentUri == game.remoteKey }
            ?: throw PluginException.NotFound("Game is not in this folder.")
    }

    companion object {
        const val ID: String = "local-folder"

        /**
         * The file name in a remote key, which is a storage document URI. The
         * document id is the last path segment, percent-encoded, and its path
         * ends with the file name. A literal `+` stays a `+`.
         */
        fun fileNameOf(remoteKey: String): String? {
            val segment = remoteKey.substringBefore('?').substringAfterLast('/')
            if (segment.isEmpty()) return null
            val documentId = try {
                java.net.URLDecoder.decode(segment.replace("+", "%2B"), Charsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                return null
            }
            return documentId.substringAfterLast('/').substringAfterLast(':').ifEmpty { null }
        }

        /**
         * The title the scan gives the file in a remote key, read from the key
         * alone. Play activity uses it for a game no longer in the folder.
         */
        fun titleOf(remoteKey: String): String? =
            fileNameOf(remoteKey)?.let(::titleFromFileName)?.trim()?.ifEmpty { null }

        const val DISPLAY_NAME: String = "Local folder"
    }
}

private inline fun <T> removalAttempt(block: () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

private class Binding(
    val generation: Int,
    val root: FolderEntry,
    val childrenOf: (FolderEntry) -> List<FolderEntry>,
    val openRom: ((String) -> InputStream?)?,
    val probePlatforms: Set<String>?,
)

private class StoredScan(
    val generation: Int,
    val scan: FolderScan,
    val hashes: Map<String, LocalRomProbe>,
) {
    val byUri: Map<String, FolderGame> by lazy { scan.games.associateBy { it.documentUri } }
}

private fun FolderGame.hasSameRomVersion(previous: FolderGame?): Boolean =
    previous != null && displayName == previous.displayName &&
        sizeBytes != null && sizeBytes == previous.sizeBytes &&
        lastModifiedMillis != null && lastModifiedMillis > 0 && lastModifiedMillis == previous.lastModifiedMillis

private data class RememberedSave(
    val slot: String,
    val contentHash: String,
    val lastPlayerId: String?,
)

private data class MergedSaves(
    val saves: Map<String, RememberedSave>,
    val result: SyncResult,
)

private fun page(scan: FolderScan, platformId: String, query: GameQuery): GamePage {
    val needle = query.text.trim()
    val matched = scan.games.filter { game ->
        game.platformId == platformId &&
            (needle.isEmpty() ||
                game.title.contains(needle, ignoreCase = true) ||
                game.fileName.contains(needle, ignoreCase = true))
    }
    val offset = query.offset.coerceAtLeast(0)
    // A negative limit is an empty page, same as zero. Zero still names the
    // next offset when this offset is inside the matches, so the caller can
    // see that a later page exists. A limit past the remainder returns that
    // remainder. An offset past the end returns an empty page.
    val limit = query.limit.coerceAtLeast(0)
    val games = matched.drop(offset).take(limit).map { it.toGame() }
    val consumed = offset + games.size
    val nextOffset = if (consumed < matched.size) consumed else null
    return GamePage(games = games, nextOffset = nextOffset, total = matched.size)
}

private fun FolderGame.toGame(): Game = Game(
    backendId = LocalFolderBackend.ID,
    remoteKey = documentUri,
    platformId = platformId,
    availability = Availability.LocalOnly,
    label = title,
)

private fun mergeSaves(prior: Map<String, RememberedSave>, observed: ObservedSaves): MergedSaves {
    if (observed.slots.isEmpty()) {
        return MergedSaves(prior, SyncResult(SyncOutcome.Unchanged))
    }
    val next = prior.toMutableMap()
    var keptBoth = false
    for (slot in observed.slots) {
        val hash = slot.contentHash.lowercase(Locale.ROOT)
        val previous = next[slot.slot]
        val archive = keptSlot(slot.slot)
        if (archive != null &&
            previous != null &&
            previous.lastPlayerId != null &&
            previous.lastPlayerId != slot.playerId &&
            previous.contentHash != hash
        ) {
            keptBoth = true
            next[archive] = previous.copy(slot = archive)
        }
        next[slot.slot] = RememberedSave(
            slot = slot.slot,
            contentHash = hash,
            lastPlayerId = slot.playerId,
        )
    }
    val result = if (keptBoth) {
        SyncResult(outcome = SyncOutcome.KeptBoth, note = "Both saves were kept.")
    } else {
        SyncResult(outcome = SyncOutcome.Unchanged)
    }
    return MergedSaves(saves = next.toMap(), result = result)
}

private const val KEPT_SUFFIX = ".kept"

/** One archive name per live slot. A name that is already an archive has none. */
private fun keptSlot(slot: String): String? =
    if (slot.endsWith(KEPT_SUFFIX)) null else slot + KEPT_SUFFIX
