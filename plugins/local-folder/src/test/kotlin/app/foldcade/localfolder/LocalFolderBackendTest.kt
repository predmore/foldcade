package app.foldcade.localfolder

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameQuery
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.MetadataProvider
import app.foldcade.api.plugin.ObservedSaves
import app.foldcade.api.plugin.ObservedSlot
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.StartDisplay
import app.foldcade.api.plugin.SyncOutcome
import java.util.ArrayDeque
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalFolderBackendTest {
    @Test
    fun identityIsSynchronousAndThereIsNoMetadataProvider() {
        val backend = newBackend(folderDir("content://roms", "roms"))
        assertEquals("local-folder", backend.id)
        assertEquals("Local folder", backend.displayName)
        assertFalse(MetadataProvider::class.java.isAssignableFrom(LocalFolderBackend::class.java))

        val declared = LocalFolderBackend::class.java.methods
            .filter { it.declaringClass == LocalFolderBackend::class.java }
        val suspendNames = declared
            .filter { method -> method.parameterTypes.any { it.name == "kotlin.coroutines.Continuation" } }
            .map { it.name }
            .filterNot { it.startsWith("access$") }
            .toSet()
        assertEquals(
            setOf(
                "connect",
                "disconnect",
                "listPlatforms",
                "listGames",
                "ensureLocal",
                "removeLocal",
                "saves",
                "unsyncedSaves",
                "serverSaves",
                "serverSaveBackups",
                "serverSaveOrigins",
                "serverSaveListing",
                "deleteServerSave",
                "cleanUpServerSaves",
                "saveReceipts", "saveServiceState", "keepAsBackups",
                "syncServerSaves",
                "playServerSave",
                "copyServerSave",
                "prepareLaunch",
                "prepareSaves",
                "fileName",
                "reconcile",
                "pendingSaveConflicts",
                "resolveSaveConflict",
                "reopenDeferredSaveConflicts",
                "beginDeviceCode",
                "pollDeviceCode",
                "rescan",
                "removeFiles",
            ),
            suspendNames,
        )
        assertFalse(suspendNames.contains("getId"))
        assertFalse(suspendNames.contains("getDisplayName"))
    }

    @Test
    fun gamesUseCanonicalIdsAndTheDocumentUri() = runBlocking {
        val backend = newBackend(
            folderDir(
                "content://roms",
                "roms",
                listOf(
                    folderDir(
                        "content://3ds",
                        "3ds",
                        listOf(folderFile("content://3ds/game", "Game.cci")),
                    ),
                    folderDir(
                        "content://nds",
                        "Nintendo DS",
                        listOf(folderFile("content://nds/game", "Cart.nds")),
                    ),
                ),
            ),
        )

        val platforms = backend.listPlatforms()
        assertEquals(listOf("nintendo-3ds", "nintendo-ds"), platforms.map { it.platformId })
        assertEquals(listOf("Nintendo 3DS", "Nintendo DS"), platforms.map { it.displayName })

        val aliasPage = backend.listGames("3ds", GameQuery())
        assertTrue(aliasPage.games.isEmpty())
        assertEquals(0, aliasPage.total)
        assertNull(aliasPage.nextOffset)
        assertEquals(0, backend.listGames("Nintendo-3DS", GameQuery()).total)

        val page = backend.listGames("nintendo-3ds", GameQuery())
        val game = page.games.single()
        assertEquals("local-folder", game.backendId)
        assertEquals("content://3ds/game", game.remoteKey)
        assertEquals("nintendo-3ds", game.platformId)
        assertEquals(Availability.LocalOnly, game.availability)
        assertEquals("Game", game.label)
        assertEquals("content://3ds/game", (backend.ensureLocal(game) as LaunchTarget.ContentUri).uri)
    }

    @Test
    fun pagesReadTheCachedScan() = runBlocking {
        val calls = AtomicInteger()
        val backend = newBackend(
            folderDir(
                "content://snes",
                "snes",
                listOf(
                    folderFile("content://c", "C.sfc"),
                    folderFile("content://a", "A.sfc"),
                    folderFile("content://b", "B.sfc"),
                    folderFile("content://other", "Other.nds"),
                ),
            ),
            childrenOf = countWalks(calls),
        )

        val first = backend.listGames("snes", GameQuery(limit = 2))
        assertEquals(listOf("A", "B"), first.games.map { it.label })
        assertEquals(2, first.nextOffset)
        assertEquals(3, first.total)
        val afterFirst = calls.get()
        assertTrue(afterFirst > 0)

        val second = backend.listGames("snes", GameQuery(offset = 2, limit = 2))
        assertEquals(listOf("C"), second.games.map { it.label })
        assertNull(second.nextOffset)
        assertEquals(3, second.total)
        assertEquals(afterFirst, calls.get())

        val found = backend.listGames("snes", GameQuery(text = "b"))
        assertEquals(listOf("B"), found.games.map { it.label })
        assertEquals(1, found.total)
        val blank = backend.listGames("snes", GameQuery(text = "   "))
        assertEquals(3, blank.total)
        assertEquals(afterFirst, calls.get())

        val ds = backend.listGames("nintendo-ds", GameQuery(text = "other"))
        assertEquals(listOf("Other"), ds.games.map { it.label })
        assertEquals("content://other", ds.games.single().remoteKey)
    }

    @Test
    fun pagingKeepsANextOffsetForAnEmptyPageInsideTheMatches() = runBlocking {
        val backend = newBackend(
            folderDir(
                "content://snes",
                "snes",
                listOf(
                    folderFile("content://c", "C.sfc"),
                    folderFile("content://a", "A.sfc"),
                    folderFile("content://b", "B.sfc"),
                ),
            ),
        )

        val zero = backend.listGames("snes", GameQuery(limit = 0))
        assertTrue(zero.games.isEmpty())
        assertEquals(0, zero.nextOffset)
        assertEquals(3, zero.total)

        val zeroLater = backend.listGames("snes", GameQuery(offset = 2, limit = 0))
        assertTrue(zeroLater.games.isEmpty())
        assertEquals(2, zeroLater.nextOffset)
        assertEquals(3, zeroLater.total)

        val zeroAtEnd = backend.listGames("snes", GameQuery(offset = 3, limit = 0))
        assertTrue(zeroAtEnd.games.isEmpty())
        assertNull(zeroAtEnd.nextOffset)
        assertEquals(3, zeroAtEnd.total)

        val negative = backend.listGames("snes", GameQuery(offset = 1, limit = -4))
        assertTrue(negative.games.isEmpty())
        assertEquals(1, negative.nextOffset)
        assertEquals(3, negative.total)

        val oversized = backend.listGames("snes", GameQuery(offset = 1, limit = 10_000))
        assertEquals(listOf("B", "C"), oversized.games.map { it.label })
        assertNull(oversized.nextOffset)
        assertEquals(3, oversized.total)

        val past = backend.listGames("snes", GameQuery(offset = 8, limit = 2))
        assertTrue(past.games.isEmpty())
        assertNull(past.nextOffset)
        assertEquals(3, past.total)

        val emptyPlatform = backend.listGames("nes", GameQuery(limit = 0))
        assertTrue(emptyPlatform.games.isEmpty())
        assertNull(emptyPlatform.nextOffset)
        assertEquals(0, emptyPlatform.total)
    }

    @Test
    fun disconnectDropsTheCacheAndKeepsRecordedSaves() = runBlocking {
        val calls = AtomicInteger()
        val backend = newBackend(
            folderDir("content://nds", "nds", listOf(folderFile("content://game", "Game.nds"))),
            childrenOf = countWalks(calls),
        )
        val game = backend.listGames("nintendo-ds", GameQuery()).games.single()
        val player = unusedPlayer("player.a")
        backend.reconcile(game, player, oneSlot("slot", "aa", player.id))
        val scanned = calls.get()

        backend.disconnect()
        val again = backend.listGames("nintendo-ds", GameQuery()).games.single()
        assertTrue(calls.get() > scanned)
        assertEquals("aa", backend.saves(again).slots.single().contentHash)
    }

    @Test(timeout = 5_000)
    fun cancellationStopsTheScanAndDoesNotPublishIt() = runBlocking {
        val calls = AtomicInteger()
        val started = CompletableFuture<Unit>()
        val release = CountDownLatch(1)
        val root = folderDir(
            "content://roms",
            "roms",
            listOf(
                folderDir("content://nds", "nds", listOf(folderFile("content://game", "Game.nds"))),
            ),
        )
        val list = indexTree(root)
        val backend = LocalFolderBackend(root.entry()) { entry ->
            if (calls.incrementAndGet() == 1) {
                started.complete(Unit)
                release.await()
            }
            list(entry)
        }
        val failure = AtomicReference<Throwable>()
        val job = launch(Dispatchers.Default) {
            try {
                backend.connect()
            } catch (thrown: Throwable) {
                failure.set(thrown)
                throw thrown
            }
        }
        try {
            started.get(2, TimeUnit.SECONDS)
            job.cancel()
        } finally {
            release.countDown()
        }
        job.join()
        assertTrue(failure.get() is CancellationException)
        assertFalse(failure.get() is PluginException)
        val stopped = calls.get()
        yield()
        assertEquals(1, stopped)
        assertEquals(stopped, calls.get())

        val platforms = backend.listPlatforms()
        assertEquals(listOf("nintendo-ds"), platforms.map { it.platformId })
        assertTrue(calls.get() > stopped)
    }

    @Test
    fun anUnknownGameIsNotFound() = runBlocking {
        val backend = newBackend(folderDir("content://roms", "roms"))
        val missing = Game(
            backendId = "local-folder",
            remoteKey = "content://missing",
            platformId = "nintendo-3ds",
            availability = Availability.LocalOnly,
            label = "Missing",
        )
        val other = missing.copy(backendId = "romm")
        assertTrue(runCatching { backend.ensureLocal(missing) }.exceptionOrNull() is PluginException.NotFound)
        assertTrue(runCatching { backend.ensureLocal(other) }.exceptionOrNull() is PluginException.NotFound)
    }

    @Test
    fun theHeroShortTextIsTheContainingFolderName() = runBlocking {
        val backend = newBackend(
            folderDir(
                "content://roms",
                "roms",
                listOf(folderDir("content://nds", "nds", listOf(folderFile("content://game", "Game.nds")))),
            ),
        )
        val game = backend.listGames("nintendo-ds", GameQuery()).games.single()
        assertEquals("nds", backend.folderName(game.remoteKey))
        assertEquals("", backend.folderName("content://missing"))
    }

    @Test
    fun aGamesFileNameIsTheScannedDisplayNameNotItsKey() = runBlocking {
        val backend = newBackend(
            folderDir("content://3ds", "3ds", listOf(folderFile("content://msf%3A12", "Rune Factory 4 (USA).cci"))),
        )
        val game = backend.listGames("nintendo-3ds", GameQuery()).games.single()
        assertEquals("Rune Factory 4 (USA).cci", backend.fileName(game))
        val gone = game.copy(remoteKey = "content://tree/primary%3AROMs/document/primary%3AROMs%2Fnds%2FTetris.nds")
        assertEquals("Tetris.nds", backend.fileName(gone))
        assertNull(backend.fileName(game.copy(backendId = "romm")))
        // A Wii U .rpx names a game folder's engine, which a USA and a Europe dump share: it never makes them one tile.
        val dump = "content://tree/primary%3AROMs/document/primary%3AROMs%2Fwiiu%2FGame%20(USA)%2Fcode%2FU-King.rpx"
        assertNull(backend.fileName(game.copy(platformId = "wiiu", remoteKey = dump)))
        assertEquals("Game.wua", backend.fileName(game.copy(platformId = "wiiu", remoteKey = "content://tree/x/document/primary%3AGame.wua")))
        val spaced = newBackend(folderDir("content://3ds", "3ds", listOf(folderFile("content://a", " Tetris.nds"))))
        val listed = spaced.listGames("nintendo-ds", GameQuery()).games.single()
        assertEquals(" Tetris.nds", spaced.fileName(listed))
    }

    @Test
    fun launchLeavesSavesWhereThePlayerWritesThem() = runBlocking {
        val backend = newBackend(
            folderDir("content://3ds", "3ds", listOf(folderFile("content://game", "Game.cci"))),
        )
        val game = backend.listGames("nintendo-3ds", GameQuery()).games.single()
        val player = unusedPlayer("player.a")
        val placement = backend.prepareLaunch(game, player)
        val target = placement.target as LaunchTarget.ContentUri
        assertEquals("content://game", target.uri)
        assertTrue(target.firmware.isEmpty())
        assertTrue(placement.savesToPlace.isEmpty())
        assertEquals(SyncOutcome.Unchanged, placement.sync.outcome)
        assertTrue(backend.saves(game).slots.isEmpty())
    }

    @Test
    fun reconcileKeepsBothWhenTwoPlayersChangeTheSameSlot() = runBlocking {
        val backend = newBackend(
            folderDir("content://nds", "nds", listOf(folderFile("content://game", "Game.nds"))),
        )
        val game = backend.listGames("nintendo-ds", GameQuery()).games.single()
        val first = unusedPlayer("player.a")
        val second = unusedPlayer("player.b")

        val recorded = backend.reconcile(game, first, oneSlot("slot", "AA", first.id))
        assertEquals(SyncOutcome.Unchanged, recorded.outcome)
        assertEquals("aa", backend.saves(game).slots.single().contentHash)

        val same = backend.reconcile(game, first, oneSlot("slot", "bb", first.id))
        assertEquals(SyncOutcome.Unchanged, same.outcome)
        assertEquals("bb", backend.saves(game).slots.single().contentHash)

        val conflict = backend.reconcile(game, second, oneSlot("slot", "cc", second.id))
        assertEquals(SyncOutcome.KeptBoth, conflict.outcome)
        assertEquals("Both saves were kept.", conflict.note)
        assertEquals(
            listOf("slot" to "cc", "slot.kept" to "bb"),
            backend.saves(game).slots.map { it.slot to it.contentHash },
        )
        assertEquals(listOf("player.b", "player.a"), backend.saves(game).slots.map { it.lastPlayerId })
        assertTrue(backend.prepareLaunch(game, second).savesToPlace.isEmpty())
    }

    @Test
    fun aLaterConflictReplacesTheSingleKeptCopy() = runBlocking {
        val backend = newBackend(
            folderDir("content://nds", "nds", listOf(folderFile("content://game", "Game.nds"))),
        )
        val game = backend.listGames("nintendo-ds", GameQuery()).games.single()
        val first = unusedPlayer("player.a")
        val second = unusedPlayer("player.b")

        backend.reconcile(game, first, oneSlot("slot", "aa", first.id))
        backend.reconcile(game, second, oneSlot("slot", "bb", second.id))
        val again = backend.reconcile(game, first, oneSlot("slot", "cc", first.id))
        assertEquals(SyncOutcome.KeptBoth, again.outcome)
        assertEquals(
            listOf("slot" to "cc", "slot.kept" to "bb"),
            backend.saves(game).slots.map { it.slot to it.contentHash },
        )
        assertEquals(listOf("player.a", "player.b"), backend.saves(game).slots.map { it.lastPlayerId })
        assertTrue(backend.saves(game).slots.none { it.slot.endsWith(".kept.kept") })

        val samePlayer = backend.reconcile(game, first, oneSlot("slot", "dd", first.id))
        assertEquals(SyncOutcome.Unchanged, samePlayer.outcome)
        assertEquals(
            listOf("slot" to "dd", "slot.kept" to "bb"),
            backend.saves(game).slots.map { it.slot to it.contentHash },
        )

        val empty = backend.reconcile(game, second, ObservedSaves(emptyList()))
        assertEquals(SyncOutcome.Unchanged, empty.outcome)
        assertEquals(2, backend.saves(game).slots.size)

        val third = unusedPlayer("player.c")
        val nested = backend.reconcile(game, third, oneSlot("slot.kept", "ee", third.id))
        assertEquals(SyncOutcome.Unchanged, nested.outcome)
        assertEquals(
            listOf("slot" to "dd", "slot.kept" to "ee"),
            backend.saves(game).slots.map { it.slot to it.contentHash },
        )
    }

    @Test
    fun eachSlotKeepsItsOwnCopy() = runBlocking {
        val backend = newBackend(
            folderDir("content://nds", "nds", listOf(folderFile("content://game", "Game.nds"))),
        )
        val game = backend.listGames("nintendo-ds", GameQuery()).games.single()
        val first = unusedPlayer("player.a")
        val second = unusedPlayer("player.b")
        backend.reconcile(
            game,
            first,
            ObservedSaves(
                slots = listOf(
                    ObservedSlot("auto", "aa", first.id, null),
                    ObservedSlot("main", "bb", first.id, null),
                ),
            ),
        )
        val conflict = backend.reconcile(
            game,
            second,
            ObservedSaves(
                slots = listOf(
                    ObservedSlot("main", "cc", second.id, null),
                    ObservedSlot("auto", "dd", second.id, null),
                ),
            ),
        )
        assertEquals(SyncOutcome.KeptBoth, conflict.outcome)
        assertEquals(
            listOf(
                "auto" to "dd",
                "auto.kept" to "aa",
                "main" to "cc",
                "main.kept" to "bb",
            ),
            backend.saves(game).slots.map { it.slot to it.contentHash },
        )
    }

    @Test
    fun theSameBytesFromAnotherPlayerAreNotArchived() = runBlocking {
        val backend = newBackend(
            folderDir("content://nds", "nds", listOf(folderFile("content://game", "Game.nds"))),
        )
        val game = backend.listGames("nintendo-ds", GameQuery()).games.single()
        val first = unusedPlayer("player.a")
        val second = unusedPlayer("player.b")
        backend.reconcile(game, first, oneSlot("slot", "aa", first.id))
        val same = backend.reconcile(game, second, oneSlot("slot", "AA", second.id))
        assertEquals(SyncOutcome.Unchanged, same.outcome)
        val recorded = backend.saves(game).slots.single()
        assertEquals("slot", recorded.slot)
        assertEquals("aa", recorded.contentHash)
        assertEquals("player.b", recorded.lastPlayerId)
    }

    @Test
    fun rememberedSavesSurviveRebindingTheFolder() = runBlocking {
        val tree = folderDir(
            "content://nds",
            "nds",
            listOf(folderFile("content://game", "Game.nds")),
        )
        val backend = newBackend(tree)
        val game = backend.listGames("nintendo-ds", GameQuery()).games.single()
        val player = unusedPlayer("player.a")
        backend.reconcile(game, player, oneSlot("slot", "aa", player.id))

        val other = folderDir(
            "content://snes",
            "snes",
            listOf(folderFile("content://other", "Other.sfc")),
        )
        backend.bindTree(other.entry(), indexTree(other))
        assertTrue(
            runCatching { backend.saves(game) }.exceptionOrNull() is PluginException.NotFound,
        )

        backend.bindTree(tree.entry(), indexTree(tree))
        assertEquals("aa", backend.saves(game).slots.single().contentHash)
    }

    @Test
    fun rescanPublishesOnlyAChangedFolder() = runBlocking {
        val files = mutableListOf(folderFile("content://a", "A.nds"))
        val tree = folderDir("content://nds", "nds")
        val backend = LocalFolderBackend(tree.entry()) { entry ->
            if (entry.documentUri == tree.uri) files.map { it.entry() } else emptyList()
        }
        assertEquals(FolderRescan.NotScanned, backend.rescan())

        assertEquals(listOf("A"), backend.listGames("nintendo-ds", GameQuery()).games.map { it.label })
        assertEquals(FolderRescan.Unchanged, backend.rescan())

        files += folderFile("content://b", "B.nds")
        assertEquals(listOf("A"), backend.listGames("nintendo-ds", GameQuery()).games.map { it.label })
        assertEquals(FolderRescan.Changed, backend.rescan())
        assertEquals(listOf("A", "B"), backend.listGames("nintendo-ds", GameQuery()).games.map { it.label })
        assertEquals(FolderRescan.Unchanged, backend.rescan())
    }

    @Test(timeout = 5_000)
    fun rescanDoesNotPublishOverARebind() = runBlocking {
        val started = CompletableFuture<Unit>()
        val release = CountDownLatch(1)
        val previous = folderDir("content://old", "nds", listOf(folderFile("content://old/game", "Old.nds")))
        val next = folderDir("content://new", "snes", listOf(folderFile("content://new/game", "New.sfc")))
        val previousChildren = indexTree(previous)
        val walks = AtomicInteger()
        val backend = LocalFolderBackend(previous.entry()) { entry ->
            if (walks.incrementAndGet() == 1) return@LocalFolderBackend previousChildren(entry)
            started.complete(Unit)
            release.await()
            previousChildren(entry) + folderFile("content://old/more", "More.nds").entry()
        }
        backend.connect()
        val rescanning = async(Dispatchers.Default) { backend.rescan() }
        try {
            started.get(2, TimeUnit.SECONDS)
            backend.bindTree(next.entry(), indexTree(next))
        } finally {
            release.countDown()
        }
        assertEquals(FolderRescan.NotScanned, rescanning.await())
        assertEquals(listOf("New"), backend.listGames("snes", GameQuery()).games.map { it.label })
    }

    @Test fun anEmptyCompletedRescanIsDistinctFromNoScan() = runBlocking {
        val tree = folderDir("content://empty", "ROMs")
        var reached = false
        var mounted = false
        val backend = LocalFolderBackend(tree.entry()) {
            reached = mounted
            emptyList()
        }
        assertEquals(FolderRescan.NotScanned, backend.rescan())
        backend.connect() // An unmounted forest can yield the same empty listing.
        assertFalse(reached)
        mounted = true
        assertEquals(FolderRescan.Unchanged, backend.rescan())
        assertTrue(reached)
        assertTrue(backend.listPlatforms().isEmpty())
        backend.disconnect()
        assertEquals(FolderRescan.NotScanned, backend.rescan())
    }

    @Test(timeout = 5_000)
    fun bindTreeDropsAnInFlightScanOfThePreviousFolder() = runBlocking {
        val started = CompletableFuture<Unit>()
        val release = CountDownLatch(1)
        val previous = folderDir(
            "content://old",
            "nds",
            listOf(folderFile("content://old/game", "Old.nds")),
        )
        val next = folderDir(
            "content://new",
            "snes",
            listOf(folderFile("content://new/game", "New.sfc")),
        )
        val previousChildren = indexTree(previous)
        val backend = LocalFolderBackend()
        val scanning = launch(Dispatchers.Default) {
            backend.bindTree(previous.entry()) { entry ->
                started.complete(Unit)
                release.await()
                previousChildren(entry)
            }
            backend.connect()
        }
        try {
            started.get(2, TimeUnit.SECONDS)
            backend.bindTree(next.entry(), indexTree(next))
        } finally {
            release.countDown()
        }
        scanning.join()
        assertEquals(listOf("New"), backend.listGames("snes", GameQuery()).games.map { it.label })
        assertTrue(backend.listGames("nintendo-ds", GameQuery()).games.isEmpty())
    }
}

private class TreeNode(
    val uri: String,
    val name: String,
    val directory: Boolean,
    val children: List<TreeNode> = emptyList(),
) {
    fun entry(): FolderEntry = FolderEntry(
        documentUri = uri,
        displayName = name,
        mimeType = if (directory) DOCUMENT_DIRECTORY_MIME else "application/octet-stream",
    )
}

private fun folderDir(uri: String, name: String, children: List<TreeNode> = emptyList()): TreeNode =
    TreeNode(uri, name, directory = true, children = children)

private fun folderFile(uri: String, name: String): TreeNode =
    TreeNode(uri, name, directory = false)

private fun indexTree(root: TreeNode): (FolderEntry) -> List<FolderEntry> {
    val byUri = HashMap<String, TreeNode>()
    val pending = ArrayDeque<TreeNode>()
    pending.add(root)
    while (pending.isNotEmpty()) {
        val node = pending.removeFirst()
        check(byUri.put(node.uri, node) == null) { "duplicate fixture uri ${node.uri}" }
        pending.addAll(node.children)
    }
    return { entry -> byUri[entry.documentUri]?.children?.map { it.entry() }.orEmpty() }
}

private fun countWalks(calls: AtomicInteger): (TreeNode) -> (FolderEntry) -> List<FolderEntry> = { root ->
    val list = indexTree(root)
    fun children(entry: FolderEntry): List<FolderEntry> {
        calls.incrementAndGet()
        return list(entry)
    }
    ::children
}

private fun newBackend(
    root: TreeNode,
    childrenOf: (TreeNode) -> (FolderEntry) -> List<FolderEntry> = { indexTree(it) },
): LocalFolderBackend = LocalFolderBackend(root.entry(), childrenOf(root))

private fun oneSlot(slot: String, hash: String, playerId: String): ObservedSaves = ObservedSaves(
    slots = listOf(
        ObservedSlot(slot = slot, contentHash = hash, playerId = playerId, contentUri = null),
    ),
)

private fun unusedPlayer(id: String): Player = object : Player {
    override val id = id
    override val displayName = id
    override val platformId = "nintendo-3ds"
    override val packageNames = listOf("app.unused")
    override val needsLocalFile = true
    override val startDisplay = StartDisplay.Primary
    override val occupiesBothDisplays = true
    override val requiresImportedGame = false

    override fun saveDeclarations(game: Game): List<SaveDeclaration> = error("not asked")

    override fun launchIntent(request: LaunchRequest): PlayerIntent = error("not asked")

    @Test
    fun aDocumentUriNamesItsFile() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3Aroms/document/" +
            "primary%3Aroms%2Fgenesis%2FDisney%20Collection%2C%20The%20-%20QuackShot%20%2B%20Castle%20(Europe).md"
        org.junit.Assert.assertEquals(
            "Disney Collection, The - QuackShot + Castle (Europe).md",
            LocalFolderBackend.fileNameOf(uri),
        )
        org.junit.Assert.assertEquals("loose.nds", LocalFolderBackend.fileNameOf("content://tree/document/primary%3Aloose.nds"))
        org.junit.Assert.assertEquals("game", LocalFolderBackend.fileNameOf("content://tree/game"))
        org.junit.Assert.assertEquals(null, LocalFolderBackend.fileNameOf("content://tree/"))
    }

    @Test
    fun aDocumentUriTitlesItsFileAsTheScanDoes() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3Aroms/document/" +
            "primary%3Aroms%2Fgba%2FPok%C3%A9mon%20-%20Emerald%20Version%20(USA%2C%20Europe)%20%5B!%5D.gba"
        org.junit.Assert.assertEquals("Pokémon - Emerald Version", LocalFolderBackend.titleOf(uri))
        org.junit.Assert.assertEquals(
            titleFromFileName("Pokémon - Emerald Version (USA, Europe) [!].gba"),
            LocalFolderBackend.titleOf(uri),
        )
        org.junit.Assert.assertEquals(null, LocalFolderBackend.titleOf("content://tree/"))
        org.junit.Assert.assertEquals(null, LocalFolderBackend.titleOf("content://tree/document/primary%3Aroms%2F%E0%A4%A"))
    }
}
