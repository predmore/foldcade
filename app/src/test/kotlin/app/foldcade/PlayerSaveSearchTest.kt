package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameFileReader
import app.foldcade.api.plugin.GamePage
import app.foldcade.api.plugin.GameQuery
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.LibraryBackend
import app.foldcade.api.plugin.ListedPlatform
import app.foldcade.api.plugin.MemoryCredentialStore
import app.foldcade.api.plugin.ObservedSaves
import app.foldcade.api.plugin.ObservedSlot
import app.foldcade.api.plugin.PLUGIN_API_MINOR
import app.foldcade.api.plugin.PLUGIN_API_VERSION
import app.foldcade.api.plugin.PlacedSave
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.api.plugin.SaveFolderSearch
import app.foldcade.api.plugin.SaveSet
import app.foldcade.api.plugin.SaveSlot
import app.foldcade.api.plugin.ServerSave
import app.foldcade.api.plugin.StartDisplay
import app.foldcade.api.plugin.SyncOutcome
import app.foldcade.api.plugin.SyncResult
import app.foldcade.host.PluginHost
import app.foldcade.plugins.hokkaido.HokkaidoPlayer
import app.foldcade.language.Copy
import app.foldcade.language.DialogButton
import app.foldcade.language.DialogKind
import app.foldcade.language.HostScreen
import app.foldcade.language.saveNotPlacedDialog
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A save found by folder name follows the same checks as one whose folders were named up front. */
class PlayerSaveSearchTest {
    private lateinit var backups: java.nio.file.Path
    private val docs = Tree()
    private val marks = MemoryMarks()
    private lateinit var saves: PlayerSaves

    @Before
    fun setUp() {
        backups = Files.createTempDirectory("search-backups")
        saves = PlayerSaves(docs, marks, backups, backups.resolve("handover"))
        docs.names[ROM] = "Need for Speed Underground 2 (USA).iso"
        docs.dir("memcards/card")
        docs.file("memcards/card/BASLUS-210651/data", "played")
        docs.file("memcards/card/BESLES-99999/data", "someone else")
    }

    @After
    fun tearDown() {
        backups.toFile().deleteRecursively()
    }

    @Test
    fun aSearchReadsOnlyTheMatchingFolders() {
        val spot = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM), forLaunch = false).single()
        assertEquals(SaveFolderSearch("memcards/card", "SLUS-21065"), spot.search)
        val read = saves.changedSince("romm", GAME, PLAYER, listOf(spot)).slots.single()
        val bytes = Files.readAllBytes(java.nio.file.Path.of(java.net.URI.create(read.contentUri)))
        val entries = saveEntries(bytes, setOf("BASLUS-210651", "BESLES-99999"))!!
        assertEquals("played", entries.getValue("BASLUS-210651/data")!!.toString(Charsets.UTF_8))
        assertTrue(entries.keys.all { it.startsWith("BASLUS-210651") })
    }

    @Test
    fun placingUpdatesTheMatchAndLeavesTheOtherGame() {
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM), forLaunch = true)
        saves.noteHandedOver("romm", GAME, PLAYER, spots, saves.changedSince("romm", GAME, PLAYER, spots))
        docs.library[SERVER] = zipOf("BASLUS-210651/data" to "server")
        val changed = mutableListOf<String>()
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed()), changed))
        assertEquals(listOf("card1"), changed)
        assertEquals("server", docs.text("memcards/card/BASLUS-210651/data"))
        assertEquals("someone else", docs.text("memcards/card/BESLES-99999/data"))
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
    }

    @Test
    fun aZipThatNamesAnotherFolderIsRefused() {
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM), forLaunch = true)
        saves.noteHandedOver("romm", GAME, PLAYER, spots, saves.changedSince("romm", GAME, PLAYER, spots))
        docs.library[SERVER] = zipOf("BASLUS-210651/data" to "server", "OTHER/data" to "no")
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed())))
        assertEquals("played", docs.text("memcards/card/BASLUS-210651/data"))
    }

    @Test
    fun noMatchingFolderIsNotUploaded() {
        docs.files.entries.removeIf { it.key.startsWith("memcards/card/BASLUS") }
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM), forLaunch = false)
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
    }

    @Test
    fun theReturnPathDoesNotWriteAndALaunchThatSetsUpCountsAsAChange() {
        val changed = mutableListOf<String>()
        assertTrue(saves.spots(Setup(), GAME, LaunchTarget.ContentUri(ROM), forLaunch = false, changed = changed).isEmpty())
        assertTrue(changed.isEmpty())
        assertFalse(docs.files.containsKey("memcards/new/note"))
        val spots = saves.spots(Setup(), GAME, LaunchTarget.ContentUri(ROM), forLaunch = true, changed = changed)
        assertEquals(listOf("card1"), changed)
        assertEquals(1, docs.files.getValue("memcards/new/note").single().toInt())
        assertEquals("memcards/new", spots.single().search?.parent)
    }

    @Test
    fun movingACardToBackupsKeepsEveryByteBeforeDeletingIt() {
        val bytes = ByteArray(32) { it.toByte() }
        docs.file("memcards/old.ps2", bytes)
        val changed = mutableListOf<String>()
        saves.spots(Mover(), GAME, LaunchTarget.ContentUri(ROM), forLaunch = true, changed = changed)
        assertEquals(listOf("card1"), changed)
        assertFalse(docs.files.containsKey("memcards/old.ps2"))
        val kept = Files.list(backups.resolve("mover")).use { stream ->
            stream.map { Files.readAllBytes(it) }.toList()
        }
        assertEquals(1, kept.size)
        assertTrue(bytes.contentEquals(kept.single()))
    }

    @Test
    fun aNameMatchesWithDashesAndUnderscoresRemoved() {
        assertTrue(saveFolderNameMatches("BASLUS-210651", "SLUS-21065"))
        assertTrue(saveFolderNameMatches("ba_slus-21065", "SLUS-21065"))
        assertFalse(saveFolderNameMatches("BESLES-99999", "SLUS-21065"))
        assertFalse(saveFolderNameMatches("_pcsx2_deleted_BASLUS-210651", "SLUS-21065"))
    }

    @Test
    fun aDeletedSaveIsNotPartOfTheGame() {
        docs.dir("memcards/card/_pcsx2_deleted_BASLUS-210651")
        docs.file("memcards/card/_pcsx2_deleted_BASLUS-210651/data", "gone")
        val spot = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM), forLaunch = false).single()
        val read = saves.changedSince("romm", GAME, PLAYER, listOf(spot)).slots.single()
        val bytes = Files.readAllBytes(java.nio.file.Path.of(java.net.URI.create(read.contentUri)))
        val entries = saveEntries(bytes, setOf("BASLUS-210651"))
        assertEquals("played", entries!!.getValue("BASLUS-210651/data")!!.toString(Charsets.UTF_8))
        assertTrue(entries.keys.none { it.startsWith("_") })
    }

    @Test
    fun aZipThatNamesADeletedSaveIsRefused() {
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM), forLaunch = true)
        saves.noteHandedOver("romm", GAME, PLAYER, spots, saves.changedSince("romm", GAME, PLAYER, spots))
        docs.library[SERVER] = zipOf(
            "BASLUS-210651/data" to "server",
            "_pcsx2_deleted_BASLUS-210651/data" to "gone",
        )
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed())))
        assertEquals("played", docs.text("memcards/card/BASLUS-210651/data"))
    }

    @Test
    fun aWriteOverDifferentBytesKeepsTheOldOnes() {
        val old = "previous".toByteArray()
        docs.file("memcards/card/note", old)
        val player = object : Player by Idle {
            override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("card1", TREE))
            override fun findSaveFolders(slot: String, game: GameFileReader, folder: SaveFolderAccess, forLaunch: Boolean): SaveFolderSearch? {
                check(folder.write("memcards/card/note", "next".toByteArray()))
                check(folder.write("memcards/card/note", "next".toByteArray()))
                return SaveFolderSearch("memcards/card", "SLUS-21065")
            }
        }
        saves.spots(player, GAME, LaunchTarget.ContentUri(ROM), forLaunch = true)
        assertEquals("next", docs.text("memcards/card/note"))
        val kept = Files.list(backups.resolve("armsx2")).use { stream ->
            stream.map { Files.readAllBytes(it) }.toList()
        }
        assertEquals(1, kept.size)
        assertTrue(old.contentEquals(kept.single()))
    }

    @Test
    fun aThrowOnTheWayBackIsNoSpotAndAThrowOnLaunchIsNotPlaced() {
        val throwing = object : Player by Idle {
            override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("card1", TREE))
            override fun findSaveFolders(slot: String, game: GameFileReader, folder: SaveFolderAccess, forLaunch: Boolean): SaveFolderSearch? =
                error("card setup failed")
        }
        assertTrue(saves.spots(throwing, GAME, LaunchTarget.ContentUri(ROM), forLaunch = false).isEmpty())
        assertThrows(SaveNotPlaced::class.java) {
            saves.spots(throwing, GAME, LaunchTarget.ContentUri(ROM), forLaunch = true)
        }
    }

    @Test
    fun edenZipMovesAcrossUsersAndCreatesTheMissingUserAndTitleFolders() {
        val player = eden(1)
        val firstPath = edenPath(1)
        docs.file("$firstPath/systemdata", "first device")
        val spots = saves.spots(player, GAME, LaunchTarget.ContentUri(ROM), forLaunch = false)
        val observed = saves.changedSince("romm", GAME, player, spots)
        val zip = Files.readAllBytes(java.nio.file.Path.of(java.net.URI.create(observed.slots.single().contentUri)))
        assertEquals(setOf(TITLE), saveZipRoots(zip))
        assertEquals("first device", saveEntries(zip, setOf(TITLE))!!.getValue("$TITLE/systemdata")!!.toString(Charsets.UTF_8))
        saves.noteHandedOver("romm", GAME, player, spots, observed)
        docs.library[SERVER] = zip

        eden(2)
        val secondPath = edenPath(2)
        assertFalse(secondPath in docs.folders)
        val destination = saves.spots(player, GAME, LaunchTarget.ContentUri(ROM), forLaunch = true)
        assertEquals(secondPath, destination.single().folders.first().path)
        val placed = PlacedSave("savedata", SERVER, md5Hex(zip))
        assertTrue(saves.place("romm", GAME, player, destination, listOf(placed)))
        assertEquals("first device", docs.text("$secondPath/systemdata"))
        assertEquals("first device", docs.text("$firstPath/systemdata"))
        assertTrue(secondPath in docs.folders)
        assertTrue(saves.changedSince("romm", GAME, player, destination).slots.isEmpty())
    }

    @Test
    fun edenMovesOnlyTheSelectedUsersProgramsIncludingNewRestoreTargets() {
        val player = eden(1)
        val program = TITLE.dropLast(1) + "F"
        val unrelated = TITLE.dropLast(2) + "10"
        val first = edenPath(1)
        docs.file("$first/system/systemdata", "menu")
        docs.file("${first.dropLast(1)}F/gene_NX", "progress")
        docs.file("${first.dropLast(2)}10/other", "unrelated")
        val source = saves.spots(player, GAME, LaunchTarget.ContentUri(ROM)).single()
        val zip = saves.readSpot(source, strict = true)!!.first
        assertEquals(setOf(TITLE, program), saveZipRoots(zip))
        eden(2)
        val destination = saves.spots(player, GAME, LaunchTarget.ContentUri(ROM))
        docs.library[SERVER] = zip
        assertTrue(saves.place("romm", GAME, player, destination, listOf(PlacedSave("savedata", SERVER, md5Hex(zip)))))
        assertEquals("menu", docs.text("${edenPath(2)}/system/systemdata"))
        assertEquals("progress", docs.text("${edenPath(2).dropLast(1)}F/gene_NX"))
        assertFalse(saves.canPlaceSave(destination, "savedata", zipOf("$unrelated/other" to "wrong game")))
        assertTrue(saves.changedSince("romm", GAME, player, destination, strict = true).slots.isEmpty())
    }

    @Test
    fun edenSetsAsideTheWholeOldZipBeforeWritingAndRefusesAChangedAgainSave() {
        val player = eden(1)
        val path = edenPath(1)
        docs.file("$path/systemdata", "old progress")
        docs.file("$path/extra", "old extra")
        val spots = saves.spots(player, GAME, LaunchTarget.ContentUri(ROM), forLaunch = true)
        saves.noteHandedOver("romm", GAME, player, spots, saves.changedSince("romm", GAME, player, spots))
        docs.library[SERVER] = zipOf("$TITLE/systemdata" to "server")
        val placed = PlacedSave("savedata", SERVER, md5Hex(docs.library.getValue(SERVER)))
        docs.beforeWrite = {
            val kept = Files.list(backups.resolve("eden")).use { it.toList() }
            val entries = saveEntries(Files.readAllBytes(kept.single()), setOf(TITLE))!!
            assertEquals("old progress", entries.getValue("$TITLE/systemdata")!!.toString(Charsets.UTF_8))
            assertEquals("old extra", entries.getValue("$TITLE/extra")!!.toString(Charsets.UTF_8))
        }
        assertTrue(saves.place("romm", GAME, player, spots, listOf(placed)))
        docs.beforeWrite = {}
        assertEquals("server", docs.text("$path/systemdata"))
        docs.file("$path/systemdata", "changed again")
        docs.library[SERVER] = zipOf("$TITLE/systemdata" to "another device")
        assertFalse(saves.place("romm", GAME, player, spots, listOf(placed.copy(contentHash = md5Hex(docs.library.getValue(SERVER))))))
        assertEquals("changed again", docs.text("$path/systemdata"))
    }

    @Test
    fun anIncomingEdenSaveWithoutAUserStopsBeforeNegotiationOrBaseline() = runBlocking {
        val player = edenPlayer()
        docs.names[ROM] = "Fantasy Life [$TITLE].nsp"
        val library = SaveLibrary().apply { remoteSlot = "savedata" }
        val awaiting = mutableListOf<String>()
        val before = docs.files.toMap()
        val failure = runCatching {
            LaunchSaves(saves, plugins(library)) { awaiting += it }.prepare(edenRoute(player), player, LaunchTarget.ContentUri(ROM))
        }.exceptionOrNull()
        assertTrue(failure is UnresolvedSaveNotPlaced)
        assertTrue((failure as UnresolvedSaveNotPlaced).needsEdenUser)
        assertEquals(1, library.listings)
        assertEquals(0, library.negotiations)
        assertTrue(marks.stored.isEmpty())
        assertTrue(awaiting.isEmpty())
        assertEquals(before, docs.files)
    }

    @Test
    fun aHeldEdenSaveWithoutAResolvedTitleStopsBeforeNegotiationOrBaseline() = runBlocking {
        val player = eden(1)
        docs.names[ROM] = "unresolved.nsp"
        val library = SaveLibrary().apply { heldSlot = "savedata" }
        val failure = runCatching {
            LaunchSaves(saves, plugins(library)) { error("no save was placed") }
                .prepare(edenRoute(player), player, LaunchTarget.ContentUri(ROM))
        }.exceptionOrNull()
        assertTrue(failure is UnresolvedSaveNotPlaced)
        assertFalse((failure as UnresolvedSaveNotPlaced).needsEdenUser)
        assertEquals(0, library.listings)
        assertEquals(0, library.negotiations)
        assertTrue(marks.stored.isEmpty())
    }

    @Test
    fun anIncomingSaveOnAnotherFoldedCopyAlsoStopsUnresolvedEden() = runBlocking {
        val player = edenPlayer()
        docs.names[ROM] = "Fantasy Life [$TITLE].nsp"
        val first = SaveLibrary()
        val second = SaveLibrary("other").apply { remoteSlot = "savedata" }
        val route = edenRoute(player)
        val other = route.saves.copy(backendId = second.id)
        val failure = runCatching {
            LaunchSaves(saves, plugins(first, second)) { error("no save was placed") }
                .prepare(route.copy(servers = listOf(route.saves, other)), player, LaunchTarget.ContentUri(ROM))
        }.exceptionOrNull()
        assertTrue(failure is UnresolvedSaveNotPlaced)
        assertEquals(1, first.listings)
        assertEquals(1, second.listings)
        assertEquals(0, first.negotiations + second.negotiations)
        assertTrue(marks.stored.isEmpty())
    }

    @Test
    fun anUnavailableListingCannotAcknowledgeAnUnplaceableEdenSave() = runBlocking {
        val player = edenPlayer()
        docs.names[ROM] = "Fantasy Life [$TITLE].nsp"
        val library = SaveLibrary().apply { listingFails = true }
        val failure = runCatching {
            LaunchSaves(saves, plugins(library)) { error("no save was placed") }
                .prepare(edenRoute(player), player, LaunchTarget.ContentUri(ROM))
        }.exceptionOrNull()
        assertTrue(failure is UnresolvedSaveNotPlaced)
        assertFalse((failure as UnresolvedSaveNotPlaced).needsEdenUser)
        val route = edenRoute(player)
        assertTrue(unresolvedSaveHold(failure) { PendingBackendLaunch("Fantasy Life", player.platformId, route, player.id, Panel.Bottom) } != null)
        assertEquals(0, library.negotiations)
        assertTrue(marks.stored.isEmpty())
    }

    @Test
    fun aResolvedEdenSaveWithAHashMismatchKeepsThePlainOkPrompt() = runBlocking {
        resolvedEdenPlacementFailure(tornWrite = false)
    }

    @Test
    fun aResolvedEdenSaveWithATornWriteKeepsThePlainOkPrompt() = runBlocking {
        resolvedEdenPlacementFailure(tornWrite = true)
    }

    private suspend fun resolvedEdenPlacementFailure(tornWrite: Boolean) {
        val player = eden(1)
        val path = edenPath(1)
        docs.file("$path/systemdata", "old progress")
        val route = edenRoute(player)
        assertEquals(1, saves.spots(player, route.saves, LaunchTarget.ContentUri(ROM), forLaunch = true).size)
        docs.library[SERVER] = zipOf("$TITLE/systemdata" to "server")
        val hash = if (tornWrite) md5Hex(docs.library.getValue(SERVER)) else "0".repeat(32)
        val library = SaveLibrary().apply {
            placement = app.foldcade.api.plugin.Placement(LaunchTarget.ContentUri(ROM), listOf(PlacedSave("savedata", SERVER, hash)))
        }
        if (tornWrite) docs.beforeWrite = {
            docs.file("$path/systemdata", "partial write")
            error("write interrupted")
        }
        val failure = runCatching {
            LaunchSaves(saves, plugins(library)) { error("no save was placed") }
                .prepare(route, player, LaunchTarget.ContentUri(ROM))
        }.exceptionOrNull()
        assertEquals(SaveNotPlaced::class.java, failure?.javaClass)
        assertEquals(1, library.negotiations)
        assertEquals(if (tornWrite) "partial write" else "old progress", docs.text("$path/systemdata"))
        val pending = unresolvedSaveHold(failure as SaveNotPlaced) { error("a failed placement must not offer a bypass") }
        assertNull(pending)
        val dialog = saveNotPlacedDialog("Fantasy Life", HostScreen.Bottom, playAnyway = pending != null)
        assertEquals(DialogKind.Ok, dialog.kind)
        assertEquals(Copy.saveNotPlacedBody, dialog.body)
        assertEquals(listOf(DialogButton.Ok), dialog.buttons)
        assertEquals(0, dialog.safeIndex)
    }

    @Test
    fun playingEdenWithoutSyncingBypassesHeldAndIncomingSavesForOnlyThisLaunch() = runBlocking {
        val player = edenPlayer()
        docs.names[ROM] = "Fantasy Life [$TITLE].nsp"
        val library = SaveLibrary().apply { remoteSlot = "savedata" }
        val launch = LaunchSaves(saves, plugins(library)) { error("no save was placed") }
        val route = edenRoute(player)
        val prepared = launch.prepare(route, player, LaunchTarget.ContentUri(ROM), syncing = saveSyncForLaunch(player, player.id))
        assertTrue(prepared.spots.isEmpty())
        assertEquals(LaunchTarget.ContentUri(ROM), prepared.target)
        assertEquals(0, library.listings)
        assertEquals(0, library.negotiations)
        assertTrue(marks.stored.isEmpty())
        assertTrue(runCatching { launch.prepare(route, player, LaunchTarget.ContentUri(ROM)) }.exceptionOrNull() is UnresolvedSaveNotPlaced)
        assertTrue(marks.stored.isEmpty())
        // The opt-out also bypasses sync when both the profile and title resolve.
        eden(1)
        launch.prepare(route, player, LaunchTarget.ContentUri(ROM), syncing = saveSyncForLaunch(player, player.id))
        assertEquals(0, library.negotiations)
        assertTrue(marks.stored.isEmpty())
    }

    @Test
    fun freshEdenWithNoIncomingSaveStartsUnplacedAndHandsOverItsNewSaveOnReturn() = runBlocking {
        val player = edenPlayer()
        docs.names[ROM] = "Fantasy Life [$TITLE].nsp"
        val library = SaveLibrary().apply { remoteSlot = "autosave" }
        val plugins = plugins(library)
        val route = edenRoute(player)
        val prepared = LaunchSaves(saves, plugins) { error("no save was placed") }.prepare(route, player, LaunchTarget.ContentUri(ROM))
        assertTrue(prepared.spots.isEmpty())
        assertEquals(LaunchTarget.ContentUri(ROM), prepared.target)
        assertEquals(0, library.negotiations)
        assertTrue(marks.stored.isEmpty())
        eden(1)
        docs.file("${edenPath(1)}/systemdata", "first boot progress")
        val returnPlan = planEdenReturn(saves, LibraryReturn("server", route.saves, player, prepared.spots, ROM, edenSession = prepared.edenSession), player)
        assertFalse(returnPlan.backupOnly)
        val returning = returnPlan.spots
        assertEquals("savedata", returning.single().slot)
        val observed = saves.changedSince("server", route.saves, player, returning)
        assertEquals(1, observed.slots.size)
        plugins.reconcile("server", route.saves, playerForSaveSpots(player, route.saves, returning), observed)
        val zip = Files.readAllBytes(java.nio.file.Path.of(java.net.URI.create(library.captured.single().contentUri)))
        assertEquals("first boot progress", saveEntries(zip, setOf(TITLE))!!.getValue("$TITLE/systemdata")!!.toString(Charsets.UTF_8))
        saves.noteHandedOver("server", route.saves, player, returning, observed)
        assertTrue(saves.changedSince("server", route.saves, player, returning).slots.isEmpty())
    }

    @Test
    fun switchedEdenUserKeepsOnlyTheFrozenAccountAsABackupAfterRestart() = runBlocking {
        val player = eden(1)
        val library = SaveLibrary().apply { placement = app.foldcade.api.plugin.Placement(LaunchTarget.ContentUri(ROM), emptyList()) }
        val plugins = plugins(library)
        val route = edenRoute(player)
        val prepared = LaunchSaves(saves, plugins) { error("no save was placed") }.prepare(route, player, LaunchTarget.ContentUri(ROM))
        docs.file("${edenPath(1)}/systemdata", "session progress")
        docs.file("${edenPath(2)}/systemdata", "other user's progress")
        docs.file("nand/system/save/8000000000000010/su/avators/profiles.dat", ByteArray(0x650).apply {
            this[0x10] = 1
            this[0x10 + 0xC8] = 2
        })
        docs.file("config/config.ini", "[System]\ncurrent_user\\default=false\ncurrent_user=1")
        val recorded = LibraryReturn("server", route.saves, player, prepared.spots, ROM, edenSession = prepared.edenSession)
        val pending = decodeLibraryReturn(recorded.encode()) { player }!!
        assertEquals(recorded.edenSession, pending.edenSession)
        val plan = planEdenReturn(saves, pending, player)
        assertTrue(plan.backupOnly)
        assertEquals(app.foldcade.language.SaveProtectionCopy.edenUserChanged, plan.change)
        assertEquals(edenPath(1), plan.spots.single().folders.first().path)

        val state = SaveProtectionStore(backups.resolve("protection"))
        val copies = SaveIncidentCopies(saves, plugins, state)
        copies.preserveEdenReturn(pending, plan)
        assertTrue(library.captured.isEmpty())
        assertEquals(app.foldcade.language.IncidentKind.MaybeNewSave, state.incidents().single().kind)
        assertTrue(state.needsBackup(player.saveFolderId(), route.saves))
        assertEquals(1, saves.queuedCopies().size)
        library.backupsOnline = true
        copies.keep(route.saves, player)
        assertTrue(saves.queuedCopies().isEmpty())
        assertEquals(listOf("backup-1"), state.incidents().single().kept)
        assertEquals("session progress", library.backupEntries.single().getValue("$TITLE/systemdata")!!.decodeToString())
    }

    @Test
    fun firstEdenCheckKeepsNewLayoutBytesAsABackupWithAnExistingLegacyMark() = runBlocking {
        val player = eden(1)
        val route = edenRoute(player)
        val game = route.saves
        val target = LaunchTarget.ContentUri(ROM)
        val legacyPath = "${edenPath(1)}/systemdata"
        docs.file(legacyPath, "previously tracked progress")
        val legacy = saves.spots(player, game, target)
        saves.noteHandedOver(game.backendId, game, player, legacy, saves.changedSince(game.backendId, game, player, legacy))
        docs.file("nand/user/save/account/${"01" + "00".repeat(15)}/$TITLE/0/systemdata", "Eden progress")

        val library = SaveLibrary().apply {
            placement = app.foldcade.api.plugin.Placement(target, emptyList())
            backupsOnline = true
        }
        val host = plugins(library)
        val state = SaveProtectionStore(backups.resolve("protection"))
        val copies = SaveIncidentCopies(saves, host, state)
        val probes = SaveProbes(android.content.ContextWrapper(null), saves, state, { error("Eden resolution supplied") }, copies)
        val pkg = player.packageNames.first()
        val root = app.foldcade.language.FolderRef("$pkg.user:root", "Eden")
        val reading = app.foldcade.language.RootReading(root, true, emptyList(), null, true, true, null)
        val snapshot = app.foldcade.language.ProbeSnapshot(100, 1, pkg, listOf(reading))
        val launch = LaunchSaves(saves, host, protectionGate = { _, _, access -> probes.check(player, snapshot, eden = access) },
            preserveOutside = copies::preserveBeforeLaunch) { error("no save was placed") }

        repeat(2) { launch.prepare(route, player, target) }
        assertTrue(library.captured.isEmpty())
        assertEquals("Eden progress", library.backupEntries.single().getValue("$TITLE/systemdata")!!.decodeToString())
        assertEquals("previously tracked progress", docs.text(legacyPath))
        assertFalse(state.needsBackup(player.saveFolderId(), game))
    }

    @Test
    fun aLaunchDoesNotWaitForItsBackupUploadAndTheCopyStaysQueuedUntilItVerifies() = runBlocking {
        val player = eden(1)
        val route = edenRoute(player)
        val game = route.saves
        val target = LaunchTarget.ContentUri(ROM)
        val legacyPath = "${edenPath(1)}/systemdata"
        docs.file(legacyPath, "previously tracked progress")
        val legacy = saves.spots(player, game, target)
        saves.noteHandedOver(game.backendId, game, player, legacy, saves.changedSince(game.backendId, game, player, legacy))
        docs.file("nand/user/save/account/${"01" + "00".repeat(15)}/$TITLE/0/systemdata", "Eden progress")

        val library = SaveLibrary().apply {
            placement = app.foldcade.api.plugin.Placement(target, emptyList())
            backupsOnline = true
        }
        val host = plugins(library)
        val state = SaveProtectionStore(backups.resolve("protection"))
        // The app's scope, held back so the test can see the launch finish first.
        val uploads = mutableListOf<suspend () -> Unit>()
        var locked = 0
        val copies = SaveIncidentCopies(saves, host, state, background = BackgroundUploads(
            launch = { uploads += it },
            withSaveFlow = { work -> locked += 1; work() },
        ))
        val probes = SaveProbes(android.content.ContextWrapper(null), saves, state, { error("Eden resolution supplied") }, copies)
        val pkg = player.packageNames.first()
        val root = app.foldcade.language.FolderRef("$pkg.user:root", "Eden")
        val reading = app.foldcade.language.RootReading(root, true, emptyList(), null, true, true, null)
        val snapshot = app.foldcade.language.ProbeSnapshot(100, 1, pkg, listOf(reading))
        val launch = LaunchSaves(saves, host, protectionGate = { _, _, access -> probes.check(player, snapshot, eden = access) },
            preserveOutside = copies::preserveBeforeLaunch) { error("no save was placed") }

        launch.prepare(route, player, target)
        // The launch is through with nothing uploaded: the copy is staged on disk and still queued.
        assertTrue(library.backupEntries.isEmpty())
        assertEquals(1, saves.queuedCopies().size)
        assertEquals(1, uploads.size)

        uploads.removeAt(0).invoke()
        assertEquals("Eden progress", library.backupEntries.single().getValue("$TITLE/systemdata")!!.decodeToString())
        assertTrue(saves.queuedCopies().isEmpty())
        // The queue was read, the copy checked still queued, and the verified copy recorded holding the save flow, never the upload.
        assertEquals(3, locked)
        assertEquals("previously tracked progress", docs.text(legacyPath))
    }

    @Test
    fun aReconnectWhileALaunchsBackupIsUploadingDoesNotUploadItAgain() = runBlocking {
        val player = eden(1)
        val route = edenRoute(player)
        val game = route.saves
        val target = LaunchTarget.ContentUri(ROM)
        val legacyPath = "${edenPath(1)}/systemdata"
        docs.file(legacyPath, "previously tracked progress")
        val legacy = saves.spots(player, game, target)
        saves.noteHandedOver(game.backendId, game, player, legacy, saves.changedSince(game.backendId, game, player, legacy))
        docs.file("nand/user/save/account/${"01" + "00".repeat(15)}/$TITLE/0/systemdata", "Eden progress")

        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val library = SaveLibrary().apply {
            placement = app.foldcade.api.plugin.Placement(target, emptyList())
            backupsOnline = true
            uploadGate = gate
        }
        val host = plugins(library)
        val state = SaveProtectionStore(backups.resolve("protection"))
        val uploads = mutableListOf<suspend () -> Unit>()
        val flow = kotlinx.coroutines.sync.Mutex()
        val background = BackgroundUploads(launch = { uploads += it }, withSaveFlow = { work -> flow.withLock { work() } })
        val copies = SaveIncidentCopies(saves, host, state, background = background)
        val probes = SaveProbes(android.content.ContextWrapper(null), saves, state, { error("Eden resolution supplied") }, copies)
        val pkg = player.packageNames.first()
        val root = app.foldcade.language.FolderRef("$pkg.user:root", "Eden")
        val reading = app.foldcade.language.RootReading(root, true, emptyList(), null, true, true, null)
        val launch = LaunchSaves(saves, host, protectionGate = { _, _, access ->
            probes.check(player, app.foldcade.language.ProbeSnapshot(100, 1, pkg, listOf(reading)), eden = access)
        }, preserveOutside = copies::preserveBeforeLaunch) { error("no save was placed") }
        launch.prepare(route, player, target)

        // The launch's Backup is on its way to RomM when the connection comes back and the queue is retried.
        val launched = async(kotlinx.coroutines.Dispatchers.Default) { uploads.removeAt(0).invoke() }
        while (library.uploadsStarted == 0) kotlinx.coroutines.delay(5)
        copies.keepAllQueued(library.id) { work -> flow.withLock { work() } }
        copies.keep(game, player)
        gate.complete(Unit)
        launched.await()

        assertEquals(1, library.uploadsStarted)
        assertEquals(1, library.backupEntries.size)
        assertTrue(saves.queuedCopies().isEmpty())
    }

    @Test
    fun aBackgroundBackupThatCannotUploadLeavesItsCopyQueued() = runBlocking {
        val player = eden(1)
        val route = edenRoute(player)
        val game = route.saves
        val target = LaunchTarget.ContentUri(ROM)
        val legacyPath = "${edenPath(1)}/systemdata"
        docs.file(legacyPath, "previously tracked progress")
        val legacy = saves.spots(player, game, target)
        saves.noteHandedOver(game.backendId, game, player, legacy, saves.changedSince(game.backendId, game, player, legacy))
        docs.file("nand/user/save/account/${"01" + "00".repeat(15)}/$TITLE/0/systemdata", "Eden progress")

        val library = SaveLibrary().apply { placement = app.foldcade.api.plugin.Placement(target, emptyList()) }
        val host = plugins(library)
        val state = SaveProtectionStore(backups.resolve("protection"))
        val uploads = mutableListOf<suspend () -> Unit>()
        val copies = SaveIncidentCopies(saves, host, state, background = BackgroundUploads(
            launch = { uploads += it },
            withSaveFlow = { work -> work() },
        ))
        val probes = SaveProbes(android.content.ContextWrapper(null), saves, state, { error("Eden resolution supplied") }, copies)
        val pkg = player.packageNames.first()
        val root = app.foldcade.language.FolderRef("$pkg.user:root", "Eden")
        val reading = app.foldcade.language.RootReading(root, true, emptyList(), null, true, true, null)
        val launch = LaunchSaves(saves, host, protectionGate = { _, _, access ->
            probes.check(player, app.foldcade.language.ProbeSnapshot(100, 1, pkg, listOf(reading)), eden = access)
        }, preserveOutside = copies::preserveBeforeLaunch) { error("no save was placed") }

        launch.prepare(route, player, target)
        uploads.removeAt(0).invoke()
        // Offline: nothing verified, so the staged copy waits for the next connection.
        assertTrue(library.backupEntries.isEmpty())
        assertEquals(1, saves.queuedCopies().size)
    }

    @Test
    fun edenRepairResolvesTheConfiguredSaveDirForTheCapturedAccount() {
        val player = eden(1)
        val game = edenRoute(player).saves
        val target = LaunchTarget.ContentUri(ROM)
        val configured = "[Data Storage]\nsave_directory=/sdcard/Android/data/dev.eden.eden_emulator/files/custom"
        val accountPath = "custom/user/save/account/${"01" + "00".repeat(15)}/$TITLE/0"
        docs.file("config/config.ini", configured)
        docs.file("${edenPath(1)}/systemdata", "legacy progress")
        docs.file("$accountPath/systemdata", "active progress")

        val access = saves.edenSaveAccess(player, game) as EdenSaveAccess.Ready
        val key = access.session()!!.repairKey()!!
        val repair = saves.edenRepairTarget(player, game, target, key)!!
        assertEquals(accountPath, repair.spot.folders.first().path)
        assertEquals(access.session(), repair.session)
        assertNull(saves.edenRepairTarget(player, game, target, null))

        docs.file("nand/system/save/8000000000000010/su/avators/profiles.dat", ByteArray(0x650).apply {
            this[0x10] = 1
            this[0x10 + 0xC8] = 2
        })
        docs.file("config/config.ini", "$configured\n[System]\ncurrent_user\\default=false\ncurrent_user=1")
        assertNull(saves.edenRepairTarget(player, game, target, key))

        docs.file("config/config.ini", "[Data Storage]\nsave_directory=/sdcard/NeedsGrant")
        assertNull(saves.edenRepairTarget(player, game, target, key))
    }

    @Test
    fun unresolvedEdenReportsTheFolderAndProfileProblems() {
        val player = eden(1)
        val game = edenRoute(player).saves
        val target = LaunchTarget.ContentUri(ROM)
        val config = "config/config.ini"
        val profiles = "nand/system/save/8000000000000010/su/avators/profiles.dat"
        fun reason() = saves.unresolvedSpot(player, game, target).reason

        docs.files.remove(profiles)
        assertEquals(app.foldcade.language.SpotIssue.NoProfile, reason())
        docs.file(profiles, byteArrayOf(1))
        assertEquals(app.foldcade.language.SpotIssue.EdenProfile, reason())
        docs.file(config, "[Data%20Storage]\nsave_directory=/sdcard/NeedsGrant")
        assertEquals(app.foldcade.language.SpotIssue.EdenGrant, reason())
        docs.file(config, "[corrupt")
        assertEquals(app.foldcade.language.SpotIssue.EdenLocation, reason())
    }

    private val switch2 = "04007EF01F8AE000"
    private val committed = "nand/user/save/0000000000000000/${"0".repeat(31)}1/$switch2"
    private var bridgeStatus = mapOf<String, Any?>("ok" to true, "installed" to true, "root" to "granted",
        "running" to false, "titleBusy" to false, "journal" to false)

    @Test fun swap2SharesOnlyThisCommittedTitleAndRefusesAnUnverifiedOrBusyBridge() {
        val player = app.foldcade.plugins.swap2native.Swap2NativePlayer()
        val tree = treeUri(DEBUG_SAVES, DATA_ID)
        val grant = SaveFolderGrant(tree, true, true, bridgePackages = setOf("com.swap2native"))
        assertNull(swap2Folder(grant.copy(write = false)))
        assertNull(swap2Folder(grant.copy(bridgePackages = emptySet())))
        val folder = swap2Folder(grant)!!
        player.bindBridge(folder)
        val bridge = SaveBridge(DeviceTransport { _, method, arg, extras ->
            assertEquals("saves.status", method)
            assertEquals("com.swap2native", arg)
            assertEquals(mapOf("document" to "$SWAP2_HOME/saves/$switch2"), extras)
            bridgeStatus
        }) { it == folder }
        saves = PlayerSaves(docs, marks, backups, backups.resolve("handover"), bridge = bridge)
        val target = LaunchTarget.ContentUri(ROM)
        val game = GAME.copy(backendId = "romm", platformId = "nintendo-switch-2")
        docs.names[ROM] = "Game.nup"
        assertTrue(saves.spots(player, game, target).isEmpty())
        docs.names[ROM] = "Game [$switch2].nup"
        val spots = saves.spots(player, game, target)
        assertTrue(player.sharesSwitchSave(game, spots))
        val spot = spots.single()
        docs.file("saves/$switch2/000/Auto", "committed")
        docs.file("saves/$switch2.work/000/Auto", "working")
        val ready = bridgeStatus + mapOf("game" to false, "open" to false)
        for (bad in listOf(ready - "titleBusy", ready + ("game" to true), ready + ("titleBusy" to true),
            ready + ("journal" to true), ready + ("open" to true))) {
            bridgeStatus = bad
            assertThrows(HokkaidoNotPlaced::class.java) { saves.checkBridge(spot, true) }
        }
        bridgeStatus = mapOf("ok" to false, "error" to "unsupported")
        val unsupported = assertThrows(HokkaidoNotPlaced::class.java) { saves.checkBridge(spot, true) }
        assertEquals("Foldcade syncs only Swap2-Native’s default save folder, and not games with a separate device save. Play anyway to keep this save on this device.", unsupported.detail)
        bridgeStatus = mapOf("ok" to false, "error" to "busy")
        val unknown = assertThrows(HokkaidoNotPlaced::class.java) { saves.checkBridge(spot, true) }
        assertEquals(app.foldcade.language.HokkaidoCopy.unavailable, unknown.detail)
        bridgeStatus = ready
        val archive = saveEntries(saves.readSpot(spot, true)!!.first, setOf(switch2))!!
        assertEquals("committed", archive.getValue("$switch2/000/Auto")!!.decodeToString())
        assertNull(saves.incomingFolderEntries(spot, saveZip(mapOf("0400A3A01EE4C000/000/Auto" to byteArrayOf(1)))))
        val incoming = saveZip(mapOf("$switch2/000/" to null, "$switch2/000/Auto" to "restored".toByteArray()))
        docs.library[SERVER] = incoming
        val placed = listOf(PlacedSave("savedata", SERVER, md5Hex(incoming)))
        assertFalse(saves.place("romm", game, player, spots, placed))
        val outside = saves.changedSince("romm", game, player, spots, strict = true)
        saves.noteHandedOver("romm", game, player, spots, outside)
        assertTrue(saves.place("romm", game, player, spots, placed))
        assertEquals("restored", docs.text("saves/$switch2/000/Auto"))
        assertEquals("working", docs.text("saves/$switch2.work/000/Auto"))
    }

    private fun hokkaido(): HokkaidoPlayer {
        val tree = HokkaidoPlayer.DEBUG_TREE
        val bridge = SaveBridge(DeviceTransport { authority, method, arg, extras ->
            assertEquals("app.foldcade.thor.debug.saves", authority)
            assertEquals("saves.status", method)
            assertEquals("hokkaido", arg)
            assertEquals(mapOf("title" to switch2), extras)
            bridgeStatus
        }) { it == tree }
        saves = PlayerSaves(docs, marks, backups, backups.resolve("handover"), bridge = bridge)
        docs.names[ROM] = "Game [$switch2].nsp"
        docs.file("config/config.ini", "[Data%20Storage]\nnand_directory=/storage/emulated/0/Android/data/dev.lichii.android/files/nand\n" +
            "save_directory\\default=true\n[System]\ncurrent_user=0\n[UI]\nPaths\\nand_directory=/storage/emulated/0/Android/data/dev.lichii.android/files/nand")
        docs.file("nand/system/save/8000000000000010/su/avators/profiles.dat", ByteArray(0x650).apply { this[0x10] = 1 })
        docs.file("$committed/000/Global", "old")
        docs.file("$committed.work/000/Global", "unfinished")
        docs.file("$committed.lock", "idle")
        docs.file("${committed}_device/000/Global", "device")
        return HokkaidoPlayer().apply { bindSaveFolder(tree) }
    }

    @Test fun hokkaidoNegotiatesCommittedProgressPlacesTheHeadAndReadsBackOnlyTheFrozenUser() = runBlocking {
        val player = hokkaido()
        val route = edenRoute(player)
        val target = LaunchTarget.ContentUri(ROM)
        val captured = saves.readSpot(saves.spots(player, route.saves, target).single(), strict = true)!!.first
        val bytes = saveZip(mapOf("$switch2/000/" to null, "$switch2/000/Global" to "head".toByteArray()))
        docs.library[SERVER] = bytes
        val library = SaveLibrary().apply {
            placement = app.foldcade.api.plugin.Placement(target, listOf(PlacedSave("savedata", SERVER, md5Hex(bytes))))
        }
        val prepared = LaunchSaves(saves, plugins(library)) {}.prepare(route, player, target)
        assertEquals("head", docs.text("$committed/000/Global"))
        assertEquals("unfinished", docs.text("$committed.work/000/Global"))
        assertEquals("idle", docs.text("$committed.lock"))
        assertEquals("device", docs.text("${committed}_device/000/Global"))
        assertEquals(md5Hex(captured), library.captured.single().contentHash)
        val archive = saveEntries(captured, setOf(switch2))!!
        assertEquals(setOf("$switch2/000/", "$switch2/000/Global"), archive.keys)
        assertEquals("old", archive.getValue("$switch2/000/Global")!!.decodeToString())
        val pending = LibraryReturn("server", route.saves, player, prepared.spots, ROM, edenSession = prepared.edenSession)
        docs.file("$committed/000/Global", "new progress")
        val live = planEdenReturn(saves, pending, player)
        assertFalse(live.backupOnly)
        assertEquals(1, saves.changedSince("server", route.saves, player, live.spots).slots.size)
        docs.file("nand/system/save/8000000000000010/su/avators/profiles.dat", ByteArray(0x650).apply { this[0x10] = 2 })
        val changed = planEdenReturn(saves, pending, player)
        assertTrue(changed.backupOnly)
        assertEquals(prepared.spots, changed.spots)
        assertEquals("Hokkaido’s user changed during play.", changed.change)
    }

    @Test fun hokkaidoKeepsTheOriginalReturnPendingUntilTheBridgeAndTitleComeBack() = runBlocking {
        val player = hokkaido()
        val game = edenRoute(player).saves
        val access = saves.edenSaveAccess(player, game) as EdenSaveAccess.Ready
        val spots = saves.spots(player, game, LaunchTarget.ContentUri(ROM))
        val pending = LibraryReturn("server", game, player, spots, ROM, edenSession = access.session())
        val store = SessionStore(MemoryPrefs())
        store.setPendingSaveReturn("server\u0000${game.remoteKey}", pending.encode())
        val issues = mutableListOf<String?>()
        suspend fun resume(): Boolean {
            val restored = decodeLibraryReturn(store.pendingSaveReturn("server\u0000${game.remoteKey}")!!) { player }!!
            assertFalse(restored.preserveAsBackup)
            return reconcilePendingSaveReturn(store, restored, { issues += it.detail }) {
                val plan = planEdenReturn(saves, it, player)
                assertFalse(plan.backupOnly)
                assertEquals(spots, plan.spots)
                val bytes = saves.readSpot(plan.spots.single())!!.first
                assertEquals("progress", saveEntries(bytes, setOf(switch2))!!["$switch2/000/Global"]!!.decodeToString())
                true
            }
        }
        docs.file("$committed/000/Global", "progress")
        player.bindSaveFolder("")
        assertFalse(resume())
        player.bindSaveFolder(HokkaidoPlayer.DEBUG_TREE)
        val config = docs.files.remove("config/config.ini")!!
        assertFalse(resume())
        docs.file("config/config.ini", config)
        val profile = "nand/system/save/8000000000000010/su/avators/profiles.dat"
        val bytes = docs.files.remove(profile)!!
        assertFalse(resume())
        docs.file(profile, bytes)
        val name = docs.names.remove(ROM)!!
        assertFalse(resume())
        docs.names[ROM] = name
        docs.afterRead = { path -> if (path == "$committed/000/Global") docs.modified[path] = (docs.modified[path] ?: 0) + 1 }
        assertFalse(resume())
        assertEquals(5, issues.size)
        assertTrue(marks.stored.isEmpty())
        docs.afterRead = {}
        assertTrue(resume())
        assertTrue(store.pendingSaveReturns().isEmpty())
    }

    @Test fun edenStillPreservesTheFrozenSpotAsABackupWhenItsConfigOrTitleIsUnavailable() {
        val player = eden(1)
        val game = edenRoute(player).saves
        val access = saves.edenSaveAccess(player, game) as EdenSaveAccess.Ready
        val spots = saves.spots(player, game, LaunchTarget.ContentUri(ROM))
        val pending = LibraryReturn("server", game, player, spots, ROM, edenSession = access.session())
        docs.names.remove(ROM)
        assertEquals(EdenReturnPlan(spots, backupOnly = true), planEdenReturn(saves, pending, player))
        docs.files.remove("config/config.ini")
        assertEquals(EdenReturnPlan(spots, backupOnly = true), planEdenReturn(saves, pending, player))
    }

    @Test fun bridgeCaptureRetriesASearchWhenBytesChangeAndRejectsUnstableMetadata() {
        val id = "$DATA_ID/aenu.aps3e/files/aps3e"
        val uri = folderDocumentUri(treeUri(DEBUG_SAVES, DATA_ID), id)
        val folder = "config/dev_hdd0/home/00000001/savedata"
        val path = "$folder/BLUS30464-ALIAS_SKATER/SKATER.P"
        val spot = SaveSpot("savedata", uri, "Skate.zip", search = SaveFolderSearch(folder, "BLUS30464"))
        val bridge = SaveBridge(DeviceTransport { _, _, arg, extras ->
            assertEquals("aenu.aps3e", arg)
            assertEquals("$id/${path.substringBeforeLast('/')}", extras["document"])
            mapOf("ok" to true, "installed" to true, "root" to "granted", "game" to false, "open" to false, "journal" to false)
        }) { it == uri }
        val saves = PlayerSaves(docs, marks, backups, backups.resolve("handover"), bridge = bridge)
        docs.file(path, "old")
        var reads = 0
        docs.afterRead = {
            if (++reads == 1) {
                docs.file(path, "new")
                docs.modified[path] = 1
            }
        }
        val zip = saves.readSpot(spot, strict = true)!!.first
        assertEquals("new", saveEntries(zip, setOf("BLUS30464-ALIAS_SKATER"))!![path.removePrefix("$folder/")]!!.decodeToString())
        assertEquals(2, reads)
        docs.afterRead = { docs.modified[path] = (docs.modified[path] ?: 0) + 1 }
        assertThrows(HokkaidoNotPlaced::class.java) { saves.readSpot(spot, strict = true) }
    }

    @Test fun hokkaidoRetriesAnInPlaceCommitAndRejectsAnUnstableTreeOrJournal() {
        val player = hokkaido()
        val spot = saves.spots(player, edenRoute(player).saves, LaunchTarget.ContentUri(ROM)).single()
        val first = "$committed/000/Auto"
        val second = "$committed/000/Global"
        docs.file(first, "old")
        var reads = 0
        docs.afterRead = { path ->
            if (path == first && ++reads == 1) {
                docs.file(first, "new")
                docs.file(second, "new")
                docs.modified[first] = 100
                docs.modified[second] = 100
            }
        }
        val zip = saveEntries(saves.readSpot(spot)!!.first, setOf(switch2))!!
        assertEquals(2, reads)
        for (name in listOf("Auto", "Global")) assertEquals("new", zip["$switch2/000/$name"]!!.decodeToString())
        reads = 0
        docs.afterRead = { path -> if (path == first) docs.file(second, "x".repeat(++reads + 3)) }
        assertThrows(HokkaidoNotPlaced::class.java) { saves.readSpot(spot) }
        assertEquals(3, reads)
        docs.afterRead = { path -> if (path == first) bridgeStatus = bridgeStatus + ("running" to (bridgeStatus["running"] != true)) }
        assertThrows(HokkaidoNotPlaced::class.java) { saves.readSpot(spot) }
        docs.afterRead = { path -> if (path == first) docs.file("$committed.new", "swap") }
        val failure = assertThrows(HokkaidoNotPlaced::class.java) { saves.readSpot(spot) }
        assertEquals(app.foldcade.language.HokkaidoCopy.journal, failure.detail)
        assertTrue(marks.stored.isEmpty())
    }

    @Test fun restoreCreatesOnlyMissingDirectoriesInParentOrderAndStopsOnRefusal() {
        val parts = committed.split('/')
        val made = mutableListOf<String>()
        fun create(refuse: String?) = ensureSaveDirectories("hokkaido", parts,
            find = { parent, name -> "hokkaido:nand".takeIf { parent == "hokkaido" && name == "nand" } },
            mkdir = { parent, name ->
                assertEquals("hokkaido:" + parts.take(made.size + 1).joinToString("/"), parent)
                made += name
                "$parent/$name".takeUnless { name == refuse }
            })
        assertEquals("hokkaido:$committed", create(null))
        assertEquals(parts.drop(1), made)
        made.clear()
        assertNull(create("save"))
        assertEquals(listOf("user", "save"), made)
    }

    @Test fun hokkaidoRestoresIntoAnEmptyStorageTreeOnlyAfterTheUserExists() = runBlocking {
        val player = hokkaido()
        val route = edenRoute(player)
        val target = LaunchTarget.ContentUri(ROM)
        docs.files.keys.removeIf { it.startsWith("nand/user/") }
        docs.folders.removeIf { it.startsWith("nand/user") }
        val profile = "nand/system/save/8000000000000010/su/avators/profiles.dat"
        val user = docs.files.remove(profile)!!
        val bytes = zipOf("$switch2/save" to "progress")
        docs.library[SERVER] = bytes
        val library = SaveLibrary().apply {
            remoteSlot = "savedata"
            placement = app.foldcade.api.plugin.Placement(target, listOf(PlacedSave("savedata", SERVER, md5Hex(bytes))))
        }
        val launch = LaunchSaves(saves, plugins(library)) {}
        suspend fun expectFirstRun() {
            val failure = runCatching { launch.prepare(route, player, target) }.exceptionOrNull() as UnresolvedSaveNotPlaced
            assertEquals(app.foldcade.language.HokkaidoCopy.firstRun, failure.detail)
            assertTrue(DialogButton.PlayWithoutSyncing in saveNotPlacedDialog("Game", HostScreen.Bottom, true, detail = failure.detail).buttons)
            assertFalse("nand/user" in docs.folders)
        }
        expectFirstRun()
        val config = docs.files.remove("config/config.ini")!!
        expectFirstRun()
        docs.file("config/config.ini", config)
        docs.file(profile, user)
        launch.prepare(route, player, target)
        assertEquals("progress", docs.text("$committed/save"))
        assertTrue(committed.substringBeforeLast('/') in docs.folders)
    }

    @Test fun hokkaidoGuardsBothStoredSpotsAndNewLaunches() {
        val player = hokkaido()
        val route = edenRoute(player)
        val target = LaunchTarget.ContentUri(ROM)
        val spots = saves.spots(player, route.saves, target)
        val spot = spots.single()
        val bytes = zipOf("$switch2/000/Global" to "server")
        docs.library[SERVER] = bytes
        val incoming = listOf(PlacedSave("savedata", SERVER, md5Hex(bytes)))
        val ready = bridgeStatus
        bridgeStatus = ready + ("root" to "denied")
        assertEquals(app.foldcade.language.HokkaidoCopy.root, assertThrows(HokkaidoNotPlaced::class.java) { saves.readSpot(spot) }.detail)
        bridgeStatus = emptyMap()
        assertEquals(app.foldcade.language.HokkaidoCopy.unavailable, assertThrows(HokkaidoNotPlaced::class.java) { saves.readSpot(spot) }.detail)
        fun place() = saves.place("server", route.saves, player, spots, incoming)
        for (flag in listOf("running", "titleBusy")) {
            bridgeStatus = ready + (flag to true)
            assertTrue(saves.readSpot(spot, strict = true) != null)
            assertThrows(HokkaidoNotPlaced::class.java) { place() }
        }
        bridgeStatus = ready + ("journal" to true)
        assertThrows(HokkaidoNotPlaced::class.java) { saves.readSpot(spot) }
        bridgeStatus = ready
        for (suffix in listOf(".new", ".re", ".restore", ".pend1", ".pend2", ".restore-set", ".old")) {
            // Program 1 of the same application (…E001): a journal for any of the game's programs blocks it.
            val sibling = committed.dropLast(1) + "1" + suffix
            docs.file(sibling, "journal")
            assertThrows(HokkaidoNotPlaced::class.java) { saves.readSpot(spot) }
            assertThrows(HokkaidoNotPlaced::class.java) { place() }
            docs.files.remove(sibling)
        }
        assertEquals("old", docs.text("$committed/000/Global"))
        assertTrue(marks.stored.isEmpty())
        docs.file("config/config.ini", "[System]\ncurrent_user=0")
        assertTrue(saves.spots(player, route.saves, target).isEmpty())
        for (key in listOf("nand_directory", "save_directory")) {
            docs.file("config/config.ini", "[Data%20Storage]\n$key=/sdcard/custom")
            assertTrue(saves.spots(player, route.saves, target).isEmpty())
            assertEquals(app.foldcade.language.HokkaidoCopy.location, saves.unresolvedSpot(player, route.saves, target).detail)
        }
    }

    private fun edenRoute(player: Player): GameRoute {
        val game = GAME.copy(backendId = "server", platformId = player.platformId)
        return GameRoute("eden", game, game)
    }

    private fun plugins(vararg libraries: LibraryBackend) = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()).apply {
        register(object : PluginEntry {
            override val apiVersion = PLUGIN_API_VERSION
            override val apiMinor = PLUGIN_API_MINOR
            override val libraries = libraries.toList()
        })
    }

    private class SaveLibrary(override val id: String = "server") : LibraryBackend {
        override val displayName = id
        var heldSlot: String? = null
        var remoteSlot: String? = null
        var listingFails = false
        var listings = 0
        var negotiations = 0
        var placement: app.foldcade.api.plugin.Placement? = null
        val captured = mutableListOf<ObservedSlot>()
        var backupsOnline = false
        val backupEntries = mutableListOf<Map<String, ByteArray?>>()
        override suspend fun connect() = Unit
        override suspend fun disconnect() = Unit
        override suspend fun listPlatforms() = emptyList<ListedPlatform>()
        override suspend fun listGames(platformId: String, query: GameQuery) = GamePage(emptyList(), null)
        override suspend fun ensureLocal(game: Game): LaunchTarget = error("already downloaded")
        override suspend fun saves(game: Game) = SaveSet(id, heldSlot?.let { listOf(SaveSlot(it, "0".repeat(32), "eden")) }.orEmpty())
        override suspend fun serverSaves(game: Game, player: Player?): List<ServerSave> {
            listings++
            check(!listingFails) { "offline" }
            return remoteSlot?.let { listOf(ServerSave("1", it, "eden", null, 0, 1, false, null)) }.orEmpty()
        }
        override suspend fun prepareLaunch(game: Game, player: Player): app.foldcade.api.plugin.Placement {
            negotiations++
            placement?.let { return it }
            error("an unresolved or declined Eden save must never enter mutating negotiation")
        }
        override suspend fun reconcile(game: Game, player: Player, observed: ObservedSaves): SyncResult {
            captured += observed.slots
            return SyncResult(SyncOutcome.Queued)
        }
        /** When set, each upload waits here, so a test can hold one in flight. */
        var uploadGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        var uploadsStarted = 0

        override suspend fun keepAsBackups(game: Game, player: Player, observed: ObservedSaves): List<String> {
            uploadsStarted += 1
            uploadGate?.await()
            check(backupsOnline)
            return observed.slots.map { slot ->
                val bytes = Files.readAllBytes(java.nio.file.Path.of(java.net.URI.create(slot.contentUri)))
                assertEquals(slot.contentHash, md5Hex(bytes))
                backupEntries += saveEntries(bytes, setOf(TITLE))!!
                "backup-${backupEntries.size}"
            }
        }
    }

    private fun eden(user: Int): app.foldcade.plugins.eden.EdenPlayer {
        docs.names[ROM] = "Fantasy Life [$TITLE].nsp"
        docs.file("nand/system/save/8000000000000010/su/avators/profiles.dat", ByteArray(0x650).apply { this[0x10] = user.toByte() })
        return edenPlayer()
    }

    private fun edenPlayer(): app.foldcade.plugins.eden.EdenPlayer {
        docs.file("config/config.ini", "[Data%20Storage]\nsave_directory=\n[System]\ncurrent_user=0")
        return app.foldcade.plugins.eden.EdenPlayer().apply { bindSaveFolder("content://dev.eden.eden_emulator.user/tree/root") }
    }

    private fun edenPath(user: Int) = "nand/user/save/0000000000000000/${"0".repeat(30)}0$user/$TITLE"

    private fun placed() = PlacedSave("card1", SERVER, md5Hex(docs.library.getValue(SERVER)))

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray =
        saveZip(entries.associate { (name, text) -> name to text.toByteArray() })

    /** Names the card's folders from the serial, which the test already knows. */
    private class Searcher : Player by Idle {
        override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("card1", TREE))
        override fun findSaveFolders(slot: String, game: GameFileReader, folder: SaveFolderAccess, forLaunch: Boolean) =
            SaveFolderSearch("memcards/card", "SLUS-21065")
    }

    /** Writes a marker. The shell must refuse that write on the way back. */
    private class Setup : Player by Idle {
        override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("card1", TREE))
        override fun findSaveFolders(slot: String, game: GameFileReader, folder: SaveFolderAccess, forLaunch: Boolean): SaveFolderSearch? {
            if (!folder.write("memcards/new/note", byteArrayOf(1))) return null
            return SaveFolderSearch("memcards/new", "SLUS-21065")
        }
    }

    /** Moves one file into Foldcade's backups. */
    private class Mover : Player by Idle {
        override val id = "mover"
        override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("card1", TREE))
        override fun findSaveFolders(slot: String, game: GameFileReader, folder: SaveFolderAccess, forLaunch: Boolean): SaveFolderSearch? {
            if (!folder.moveToBackup("memcards/old.ps2")) return null
            return SaveFolderSearch("memcards/new", "SLUS-21065")
        }
    }

    private class Tree : SaveDocuments {
        val names = mutableMapOf<String, String>()
        val library = mutableMapOf<String, ByteArray>()
        val files = sortedMapOf<String, ByteArray>()
        val folders = sortedSetOf<String>()
        var beforeWrite: () -> Unit = {}
        var afterRead: (String) -> Unit = {}
        val modified = mutableMapOf<String, Long>()

        fun dir(path: String) {
            var folder = path
            while (folder.isNotEmpty()) {
                folders += folder
                folder = folder.substringBeforeLast('/', "")
            }
        }

        fun file(path: String, text: String) = file(path, text.toByteArray())

        fun file(path: String, bytes: ByteArray) {
            dir(path.substringBeforeLast('/', ""))
            files[path] = bytes
        }

        fun text(path: String): String? = files[path]?.toString(Charsets.UTF_8)

        override fun displayName(uri: String) = names[uri]
        override fun find(folderUri: String, name: String) = "$TREE/$name".takeIf { name in files }
        override fun create(folderUri: String, name: String): String {
            dir(name.substringBeforeLast('/', ""))
            files[name] = ByteArray(0)
            return "$TREE/$name"
        }
        override fun read(uri: String) = library[uri] ?: uri.removePrefix("$TREE/").let { path ->
            files[path]?.also { afterRead(path) }
        }
        override fun write(uri: String, bytes: ByteArray) {
            beforeWrite()
            files[uri.removePrefix("$TREE/")] = bytes
        }
        override fun list(folderUri: String, name: String): List<SaveEntry>? {
            if (name !in folders) return null
            val below = "$name/"
            return folders.filter { it.startsWith(below) }.map { SaveEntry(it.removePrefix(below), "$TREE/$it", true) } +
                files.keys.filter { it.startsWith(below) }.map { SaveEntry(it.removePrefix(below), "$TREE/$it", false) }
        }

        override fun delete(uri: String): Boolean {
            val path = uri.removePrefix("$TREE/")
            val gone = files.remove(path) != null
            files.keys.removeIf { it.startsWith("$path/") }
            return gone || !files.containsKey(path)
        }
        override fun createFolder(folderUri: String, name: String): Boolean {
            dir(name)
            return true
        }
        override fun children(folderUri: String, path: String): List<SaveChild>? {
            if (path.isNotEmpty() && path !in folders) return null
            val prefix = if (path.isEmpty()) "" else "$path/"
            val found = linkedMapOf<String, SaveChild>()
            for (folder in folders) {
                val rest = folder.removePrefix(prefix)
                if (!folder.startsWith(prefix) || rest.isEmpty() || '/' in rest) continue
                found[rest] = SaveChild(rest, "$TREE/$folder", true, 0)
            }
            for ((file, bytes) in files) {
                val rest = file.removePrefix(prefix)
                if (!file.startsWith(prefix) || rest.isEmpty() || '/' in rest) continue
                found[rest] = SaveChild(rest, "$TREE/$file", false, bytes.size.toLong(), modified[file] ?: 0)
            }
            return found.values.toList()
        }
    }

    private class MemoryMarks : SaveMarks {
        val stored = mutableMapOf<String, String>()
        override fun mark(key: String) = stored[key]
        override fun setMark(key: String, hash: String) {
            stored[key] = hash
        }
        override fun clearMark(key: String) {
            stored.remove(key)
        }
    }

    private companion object {
        const val TITLE = "0100755017EE0000"
        const val TREE = "content://tree/arms"
        const val ROM = "content://roms/nfsu2.iso"
        const val SERVER = "lib://card1"
        val GAME = Game("romm", "37", "playstation-2", Availability.Cached, "Need for Speed Underground 2")
        val Idle = object : Player {
            override val id = "armsx2"
            override val displayName = "ARMSX2"
            override val platformId = "playstation-2"
            override val packageNames = emptyList<String>()
            override val needsLocalFile = true
            override val startDisplay = StartDisplay.PickerChoice
            override val occupiesBothDisplays = false
            override val requiresImportedGame = false
            override fun saveDeclarations(game: Game) = emptyList<SaveDeclaration>()
            override fun launchIntent(request: LaunchRequest): PlayerIntent = error("unused")
        }
        val PLAYER = Searcher()
    }
}
