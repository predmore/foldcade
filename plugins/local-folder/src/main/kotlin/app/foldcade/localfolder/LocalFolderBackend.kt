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
import app.foldcade.api.plugin.SaveSet
import app.foldcade.api.plugin.SaveSlot
import app.foldcade.api.plugin.SyncOutcome
import app.foldcade.api.plugin.SyncResult
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A completed unchanged scan is still an answer from a reconnected library. */
enum class FolderRescan { NotScanned, Unchanged, Changed }

/** An in-place rename whose new location is known even if its verification fails. */
class LocalRemovalHold(val ready: () -> Boolean, val restore: () -> Boolean, val delete: () -> Boolean)

data class LocalRemoval(val removed: List<String>, val leftovers: Leftovers? = null) {
    enum class Leftovers { Rollback, Cleanup }
}

const val LOCAL_REMOVAL_PREFIX = ".foldcade-remove-"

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
     * Replaces any tree already set and drops the cached scan.
     * A scan that started on the previous tree does not publish after this returns.
     * The generation is the check. This method does not take [gate].
     */
    fun bindTree(root: FolderEntry, childrenOf: (FolderEntry) -> List<FolderEntry>) {
        val ticket = generation.incrementAndGet()
        val next = Binding(ticket, root, childrenOf)
        while (true) {
            val current = binding.get()
            if (current != null && current.generation > ticket) return
            stored = null
            if (binding.compareAndSet(current, next)) return
        }
    }

    /** The `.steam` files the last finished scan found. Empty before one has run. */
    fun steamShortcuts(): List<SteamShortcut> = stored?.scan?.steamShortcuts.orEmpty()

    /**
     * Walks the bound tree again and publishes the result when it differs from
     * the cached scan. Pages keep reading the cached scan until then. An unchanged
     * completed scan is distinct from a missing or superseded one.
     */
    suspend fun rescan(): FolderRescan {
        val current = binding.get() ?: return FolderRescan.NotScanned
        val before = published() ?: return FolderRescan.NotScanned
        val scan = scanOf(current)
        return gate.withLock {
            if (published() !== before) return@withLock FolderRescan.NotScanned
            if (scan == before) return@withLock FolderRescan.Unchanged
            publish(current.generation, scan)
            if (published() === scan) FolderRescan.Changed else FolderRescan.NotScanned
        }
    }

    /** The finished scan's media locations. Reading these never starts another tree walk. */
    fun mediaScan(): FolderScan? = published()

    private val gate = Mutex()
    private val remembered = HashMap<String, Map<String, RememberedSave>>()

    override suspend fun connect() {
        val current = binding.get() ?: throw PluginException.Unavailable("Choose a folder.")
        val scan = scanOf(current)
        gate.withLock { publish(current.generation, scan) }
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

    /** A bundle is removed from the library only after every file has been moved aside. */
    suspend fun removeFiles(
        game: Game,
        expected: List<String>,
        canDelete: (String) -> Boolean,
        hold: (String) -> LocalRemovalHold?,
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
                staged = allHeld && binding.get() === current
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
            published()?.let { return it }
            val current = binding.get() ?: throw PluginException.Unavailable("Choose a folder.")
            val scan = scanOf(current)
            val fresh = gate.withLock {
                val latest = binding.get()
                if (latest == null || latest.generation != current.generation) {
                    null
                } else {
                    published() ?: scan.also { publish(current.generation, it) }
                }
            }
            if (fresh != null) return fresh
        }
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

    /** Publishes [scan] only when [ticket] is still the bound tree. */
    private fun publish(ticket: Int, scan: FolderScan) {
        val current = binding.get()
        if (current == null || current.generation != ticket) return
        stored = StoredScan(ticket, scan)
        val latest = binding.get()
        if (latest == null || latest.generation != ticket) {
            stored = null
        }
    }

    private fun published(): FolderScan? {
        val current = binding.get() ?: return null
        val snap = stored ?: return null
        return if (snap.generation == current.generation) snap.scan else null
    }

    /**
     * The file's display name from the last scan. A game the scan does not hold
     * falls back to the name in its key, which a provider with opaque ids lacks.
     */
    override suspend fun fileName(game: Game): String? {
        if (game.backendId != id) return null
        val current = binding.get()
        val snap = stored?.takeIf { current != null && it.generation == current.generation }
        return snap?.byUri?.get(game.remoteKey)?.displayName ?: fileNameOf(game.remoteKey)
    }

    /**
     * Display name of the directory that contains [remoteKey].
     * Empty when this library has no published scan, or the file has no directory.
     * The shell uses it as the hero short text. It does not parse [remoteKey].
     */
    fun folderName(remoteKey: String): String {
        val scan = published() ?: return ""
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
)

private class StoredScan(
    val generation: Int,
    val scan: FolderScan,
) {
    val byUri: Map<String, FolderGame> by lazy { scan.games.associateBy { it.documentUri } }
}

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
