package app.foldcade.localfolder

import app.foldcade.api.plugin.GameQuery
import app.foldcade.api.plugin.PluginException
import kotlinx.coroutines.runBlocking
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalRemovalTest {
    private val root = dir("roms")
    private val system = dir("psx")
    private val cue = file("One.cue", "FILE \"One.bin\" BINARY\n  TRACK 01 MODE2/2352")
    private val bin = file("One.bin")
    private val other = file("Two.chd")
    private val list = file("Game.m3u", "One.cue\nTwo.chd")

    @Test fun theRecordIsWrittenAfterEveryFileIsHiddenAndBeforeAnyUnlink() = runBlocking {
        val backend = backend { listOf(list, cue, bin, other) }
        val game = backend.listGames("playstation", GameQuery()).games.single()
        val files = backend.mediaScan()!!.removalFiles.getValue(game.remoteKey)
        assertEquals(listOf(list, cue, bin, other).map { it.documentUri }, files)
        val events = mutableListOf<String>()
        val result = backend.removeFiles(game, files, { true }, hold = { uri ->
            events += "hold $uri"
            LocalRemovalHold({ true }, { error("Unexpected rollback") }) { events += "delete $uri"; true }
        }, commit = { events += "commit"; true }, delete = { error("Unlink of original file") })
        assertEquals(LocalRemoval(files), result)
        assertEquals(files.map { "hold $it" } + "commit" + files.map { "delete $it" }, events)
    }

    @Test fun refusalChecksAllFilesBeforeRemovingAnyAndDetectsChangedDescriptors() = runBlocking {
        var cueBody = cue
        val backend = backend { listOf(cueBody, bin, other) }
        val game = backend.listGames("playstation", GameQuery()).games.first { it.remoteKey == cue.documentUri }
        val files = backend.mediaScan()!!.removalFiles.getValue(game.remoteKey)
        var deletes = 0
        suspend fun remove(writable: (String) -> Boolean): Boolean = try {
            backend.removeFiles(game, files, writable, hold = { error("Unexpected rename") }, commit = { error("Unexpected commit") }) {
                deletes++; true
            }
            false
        } catch (_: PluginException.Unavailable) { true }
        assertTrue(remove { it == cue.documentUri })
        cueBody = cue.copy(text = "FILE \"Missing.bin\" BINARY")
        assertTrue(remove { true })
        assertEquals(0, deletes)
    }

    @Test fun aRenameFailureRestoresEveryMovedFileWithoutUnlinking() = runBlocking {
        val originals = listOf(list, cue, bin, other)
        val working = originals.toMutableList()
        val backend = backend { working.toList() }
        val game = backend.listGames("playstation", GameQuery()).games.single()
        val files = backend.mediaScan()!!.removalFiles.getValue(game.remoteKey)

        val result = backend.removeFiles(game, files, { true }, hold = { uri ->
            if (uri == bin.documentUri) throw IllegalStateException("Rename failed")
            stage(working, uri) { error("Unlink after a failed rename") }
        }, commit = { error("Commit after a failed rename") }, delete = { error("Unlink of original file") })

        assertEquals(LocalRemoval(emptyList()), result)
        assertEquals(originals.toSet(), working.toSet())
        assertEquals(listOf(game), backend.listGames("playstation", GameQuery()).games)
    }

    @Test fun aRecordThatCannotBeWrittenRestoresEveryFileWithoutUnlinking() = runBlocking {
        val originals = listOf(list, cue, bin, other)
        val working = originals.toMutableList()
        val backend = backend { working.toList() }
        val game = backend.listGames("playstation", GameQuery()).games.single()
        val files = backend.mediaScan()!!.removalFiles.getValue(game.remoteKey)
        for (commit in listOf({ false }, { throw IllegalStateException("Disk full") })) {
            val result = backend.removeFiles(game, files, { true }, hold = { uri ->
                stage(working, uri) { error("Unlink without a record") }
            }, commit = commit, delete = { error("Unlink of original file") })
            assertEquals(LocalRemoval(emptyList()), result)
            assertEquals(originals.toSet(), working.toSet())
        }
    }

    @Test fun aSingleFileOnlyNeedsDeletePermission() = runBlocking {
        val backend = backend { listOf(other) }
        val game = backend.listGames("playstation", GameQuery()).games.single()
        val files = backend.mediaScan()!!.removalFiles.getValue(game.remoteKey)
        val result = backend.removeFiles(game, files, { true }, hold = { error("Unexpected rename") },
            commit = { error("A single file needs no record") }) { it == other.documentUri }
        assertEquals(LocalRemoval(files), result)
    }

    @Test fun aFailedRollbackReportsHoldingFilesWithoutUnlinkingAny() = runBlocking {
        val working = mutableListOf(cue, bin)
        val backend = backend { working.toList() }
        val game = backend.listGames("playstation", GameQuery()).games.single()
        val files = backend.mediaScan()!!.removalFiles.getValue(game.remoteKey)
        val result = backend.removeFiles(game, files, { true }, hold = { uri ->
            if (uri == bin.documentUri) null else {
                val moved = stage(working, uri) { throw AssertionError("Unlink after a failed rename") }
                LocalRemovalHold(moved.ready, { false }, moved.delete)
            }
        }, commit = { throw AssertionError("Commit after a failed rename") }, delete = { throw AssertionError("Unlink of original file") })

        assertEquals(LocalRemoval(emptyList(), LocalRemoval.Leftovers.Rollback), result)
        assertEquals(setOf(localRemovalHoldingName(OPERATION, cue.displayName), bin.displayName), working.map { it.displayName }.toSet())
        val group = localRemovalGroups(named(scanned(working))).single()
        assertEquals("One", group.title)
    }

    @Test fun aFailedUnlinkLeavesOnlyHiddenHoldingFilesAndReportsWhatWasFreed() = runBlocking {
        val unrelated = file("Unrelated.chd")
        val working = mutableListOf(list, cue, bin, other, unrelated)
        val backend = backend { working.toList() }
        val game = backend.listGames("playstation", GameQuery()).games.first { it.remoteKey == list.documentUri }
        val files = backend.mediaScan()!!.removalFiles.getValue(game.remoteKey)
        val result = backend.removeFiles(game, files, { true }, hold = { uri ->
            stage(working, uri) { held ->
                if (uri == cue.documentUri) throw IllegalStateException("Unlink failed")
                if (uri != bin.documentUri) working.remove(held) else false
            }
        }, commit = { true }, delete = { error("Unlink of original file") })

        assertEquals(LocalRemoval(listOf(list.documentUri, other.documentUri), LocalRemoval.Leftovers.Cleanup), result)
        assertEquals(setOf(unrelated.displayName, localRemovalHoldingName(OPERATION, cue.displayName),
            localRemovalHoldingName(OPERATION, bin.displayName)), working.map { it.displayName }.toSet())
        assertEquals(FolderRescan.Changed, backend.rescan())
        assertEquals(unrelated.documentUri, backend.listGames("playstation", GameQuery()).games.single().remoteKey)
        val leftovers = backend.mediaScan()!!.removalLeftovers
        assertEquals(2, leftovers.size)
        assertTrue(leftovers.all { it.folderName == system.displayName && it.folder == system.documentUri })
        val group = localRemovalGroups(named(leftovers)).single()
        assertEquals("One", group.title)
        assertEquals(setOf(cue.displayName, bin.displayName), group.files.map { it.second.original }.toSet())
    }

    @Test fun holdingNamesReadBackTheirRemoval() {
        val id = OPERATION.toString()
        assertEquals(LocalRemovalName(id, "One (Track 2).bin"), localRemovalName(localRemovalHoldingName(OPERATION, "One (Track 2).bin")))
        assertEquals(LocalRemovalName(id, "-x.cue"), localRemovalName("$LOCAL_REMOVAL_PREFIX$id--x.cue"))
        for (name in listOf("One.cue", "$LOCAL_REMOVAL_PREFIX-One.cue", "${LOCAL_REMOVAL_PREFIX}test-Game.cue", "$LOCAL_REMOVAL_PREFIX$id-",
            "${LOCAL_REMOVAL_PREFIX}done-$id-Game.cue", "$LOCAL_REMOVAL_PREFIX${id.uppercase()}-Game.cue")) {
            assertNull(name, localRemovalName(name))
        }
    }

    @Test fun leftoversGroupByRemovalAndFolder() {
        val second = UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7")
        fun hidden(name: String, folder: String = system.documentUri) = LocalRemovalLeftover(file(name), "psx", folder)
        val groups = localRemovalGroups(named(listOf(
            hidden(localRemovalHoldingName(OPERATION, "Game (Disc 1).cue")),
            hidden(localRemovalHoldingName(OPERATION, "Game.m3u")),
            hidden(localRemovalHoldingName(OPERATION, "Game (Disc 1).bin"), folder = "content://roms/backup"),
            hidden(localRemovalHoldingName(second, "Other (Track 2).bin")),
            hidden(localRemovalHoldingName(second, "Other (Track 1).bin")),
            hidden("${LOCAL_REMOVAL_PREFIX}not-ours.bin"),
        )))
        // A copy of one removal's file in another folder is a group of its own.
        assertEquals(listOf(OPERATION.toString() to system.documentUri, OPERATION.toString() to "content://roms/backup",
            second.toString() to system.documentUri), groups.map { it.operation to it.folder })
        assertEquals(listOf("Game", "Game (Disc 1)", "Other"), groups.map { it.title })
    }

    @Test fun namesTooLongToHideAreRefusedBeforeAnythingMoves() {
        val longest = "a".repeat(255 - localRemovalHoldingName(OPERATION, "").length - 4) + ".bin"
        assertTrue(localRemovalNamesFit(longest))
        assertFalse(localRemovalNamesFit("a$longest"))
        // The limit is in bytes, as Android's providers count it.
        assertFalse(localRemovalNamesFit("é".repeat(120) + ".bin"))
        assertTrue(localRemovalNamesFit("Final Fantasy VII (USA) (Disc 1).cue"))
    }

    @Test fun twoEntryPointsCannotDeleteASharedDisc() = runBlocking {
        val duplicate = file("Other.m3u", "Two.chd")
        val backend = backend { listOf(list, duplicate, cue, bin, other) }
        backend.listPlatforms()
        assertNull(backend.mediaScan()!!.removalFiles[list.documentUri])
        assertNull(backend.mediaScan()!!.removalFiles[duplicate.documentUri])
    }

    private fun backend(contents: () -> List<FolderEntry>) = LocalFolderBackend(root) { folder ->
        if (folder == root) listOf(system) else contents()
    }

    /** Renames as Storage does, to the holding name. */
    private fun stage(working: MutableList<FolderEntry>, uri: String, delete: (FolderEntry) -> Boolean): LocalRemovalHold {
        val original = working.single { it.documentUri == uri }
        val held = original.copy(documentUri = "$uri-held", displayName = localRemovalHoldingName(OPERATION, original.displayName))
        working[working.indexOf(original)] = held
        return LocalRemovalHold({ true }, { working.remove(held).also { if (it) working += original } }, { delete(held) })
    }

    private fun named(leftovers: List<LocalRemovalLeftover>) =
        leftovers.mapNotNull { leftover -> localRemovalName(leftover.entry.displayName)?.let { leftover to it } }

    private fun scanned(working: List<FolderEntry>): List<LocalRemovalLeftover> =
        scanFolderTree(root) { folder -> if (folder == root) listOf(system) else working }.removalLeftovers

    private companion object {
        val OPERATION: UUID = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e")
    }

    private fun dir(name: String) = FolderEntry("content://roms/$name", name, DOCUMENT_DIRECTORY_MIME)
    private fun file(name: String, text: String? = null) = FolderEntry("content://roms/psx/$name", name, "application/octet-stream", text)
}
