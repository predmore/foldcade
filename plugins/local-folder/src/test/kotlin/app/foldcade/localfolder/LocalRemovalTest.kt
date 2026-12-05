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

    @Test fun playlistMovesEveryDiscAndTrackBeforeUnlinkingAny() = runBlocking {
        val backend = backend { listOf(list, cue, bin, other) }
        val game = backend.listGames("playstation", GameQuery()).games.single()
        val files = backend.mediaScan()!!.removalFiles.getValue(game.remoteKey)
        assertEquals(listOf(list, cue, bin, other).map { it.documentUri }, files)
        val moved = mutableListOf<String>()
        val events = mutableListOf<String>()
        val result = backend.removeFiles(game, files, { true }, hold = { uri ->
            moved += uri
            LocalRemovalHold({ true }, { error("Unexpected rollback") }, { events += "commit $uri"; true }) {
                assertEquals(files, moved)
                events += "delete $uri"
                true
            }
        }, delete = { error("Unlink of original file") })
        assertEquals(LocalRemoval(files), result)
        // Only the entry point is marked, after every file is hidden, and it is unlinked last.
        assertEquals(listOf("commit ${list.documentUri}") + files.drop(1).map { "delete $it" } + "delete ${list.documentUri}", events)
    }

    @Test fun refusalChecksAllFilesBeforeRemovingAnyAndDetectsChangedDescriptors() = runBlocking {
        var cueBody = cue
        val backend = backend { listOf(cueBody, bin, other) }
        val game = backend.listGames("playstation", GameQuery()).games.first { it.remoteKey == cue.documentUri }
        val files = backend.mediaScan()!!.removalFiles.getValue(game.remoteKey)
        var deletes = 0
        suspend fun remove(writable: (String) -> Boolean): Boolean = try {
            backend.removeFiles(game, files, writable, hold = { error("Unexpected rename") }) { deletes++; true }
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
        }, delete = { error("Unlink of original file") })

        assertEquals(LocalRemoval(emptyList()), result)
        assertEquals(originals.toSet(), working.toSet())
        assertEquals(listOf(game), backend.listGames("playstation", GameQuery()).games)
    }

    @Test fun aFailedCommitRestoresEveryFileWithoutUnlinking() = runBlocking {
        val originals = listOf(list, cue, bin, other)
        val working = originals.toMutableList()
        val backend = backend { working.toList() }
        val game = backend.listGames("playstation", GameQuery()).games.single()
        val files = backend.mediaScan()!!.removalFiles.getValue(game.remoteKey)

        val result = backend.removeFiles(game, files, { true }, hold = { uri ->
            val moved = stage(working, uri) { error("Unlink without a committed marker") }
            LocalRemovalHold(moved.ready, moved.restore, { false }, moved.delete)
        }, delete = { error("Unlink of original file") })

        assertEquals(LocalRemoval(emptyList()), result)
        assertEquals(originals.toSet(), working.toSet())
    }

    @Test fun aSingleFileOnlyNeedsDeletePermission() = runBlocking {
        val backend = backend { listOf(other) }
        val game = backend.listGames("playstation", GameQuery()).games.single()
        val files = backend.mediaScan()!!.removalFiles.getValue(game.remoteKey)
        val result = backend.removeFiles(game, files, { true }, hold = { error("Unexpected rename") }) { it == other.documentUri }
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
                LocalRemovalHold(moved.ready, { false }, { throw AssertionError("Commit after a failed rename") }, moved.delete)
            }
        }, delete = { throw AssertionError("Unlink of original file") })

        assertEquals(LocalRemoval(emptyList(), LocalRemoval.Leftovers.Rollback), result)
        assertEquals(setOf(localRemovalHoldingName(OPERATION, cue.displayName), bin.displayName), working.map { it.displayName }.toSet())
        // Never committed: Storage offers its names back, never a delete.
        val group = localRemovalGroups(scanned(working)).single()
        assertFalse(group.committed)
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
                if (uri == cue.documentUri) throw IllegalStateException("Unlink failed after the entry point was removed")
                if (uri != bin.documentUri) working.remove(held) else false
            }
        }, delete = { error("Unlink of original file") })

        // The playlist marks the removal as committed, so it stays while anything else is left.
        assertEquals(LocalRemoval(listOf(other.documentUri), LocalRemoval.Leftovers.Cleanup), result)
        assertEquals(setOf(unrelated.displayName, localRemovalDoneName(OPERATION, list.displayName),
            localRemovalHoldingName(OPERATION, cue.displayName), localRemovalHoldingName(OPERATION, bin.displayName)),
            working.map { it.displayName }.toSet())
        assertEquals(FolderRescan.Changed, backend.rescan())
        assertEquals(unrelated.documentUri, backend.listGames("playstation", GameQuery()).games.single().remoteKey)
        val scan = backend.mediaScan()!!
        assertEquals(3, scan.removalLeftovers.size)
        assertTrue(scan.removalLeftovers.all { it.folderName == system.displayName })
        val group = localRemovalGroups(scan.removalLeftovers).single()
        assertTrue(group.committed)
        assertEquals("Game", group.title)
        assertEquals(setOf(list.displayName, cue.displayName, bin.displayName), group.files.map { it.second.original }.toSet())
    }

    @Test fun aFailedMarkerUnlinkLeavesOnlyTheCommittedMarker() = runBlocking {
        val working = mutableListOf(cue, bin)
        val backend = backend { working.toList() }
        val game = backend.listGames("playstation", GameQuery()).games.single()
        val files = backend.mediaScan()!!.removalFiles.getValue(game.remoteKey)
        val result = backend.removeFiles(game, files, { true }, hold = { uri ->
            stage(working, uri) { held -> if (uri == cue.documentUri) false else working.remove(held) }
        }, delete = { error("Unlink of original file") })
        assertEquals(LocalRemoval(listOf(bin.documentUri), LocalRemoval.Leftovers.Cleanup), result)
        assertEquals(listOf(localRemovalDoneName(OPERATION, cue.displayName)), working.map { it.displayName })
        assertTrue(localRemovalGroups(scanned(working)).single().committed)
    }

    @Test fun holdingNamesReadBackTheirRemovalAndWhetherItCommitted() {
        val id = OPERATION.toString()
        assertEquals(LocalRemovalName(id, "One (Track 2).bin", committed = false),
            localRemovalName(localRemovalHoldingName(OPERATION, "One (Track 2).bin")))
        assertEquals(LocalRemovalName(id, "Game.m3u", committed = true), localRemovalName(localRemovalDoneName(OPERATION, "Game.m3u")))
        // Names from before the marker are the same as a holding name, so they are never taken as committed.
        assertEquals(LocalRemovalName(id, "-x.cue", committed = false), localRemovalName("$LOCAL_REMOVAL_PREFIX$id--x.cue"))
        for (name in listOf("One.cue", "$LOCAL_REMOVAL_PREFIX-One.cue", "${LOCAL_REMOVAL_PREFIX}test-Game.cue", "$LOCAL_REMOVAL_PREFIX$id-",
            "${LOCAL_REMOVAL_PREFIX}done-test-Game.cue", "$LOCAL_REMOVAL_PREFIX${id.uppercase()}-Game.cue")) {
            assertNull(name, localRemovalName(name))
        }
    }

    @Test fun leftoversGroupByRemovalAndOneDoneNameCommitsTheGroup() {
        val second = UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7")
        fun hidden(name: String) = LocalRemovalLeftover(file(name), "psx", listOf(system.documentUri, root.documentUri))
        val groups = localRemovalGroups(listOf(
            hidden(localRemovalHoldingName(OPERATION, "Game (Disc 1).cue")),
            hidden(localRemovalDoneName(OPERATION, "Game.m3u")),
            hidden(localRemovalHoldingName(second, "Other (Track 2).bin")),
            hidden(localRemovalHoldingName(second, "Other (Track 1).bin")),
            hidden("${LOCAL_REMOVAL_PREFIX}not-ours.bin"),
        )).associateBy { it.operation }
        assertEquals(setOf(OPERATION.toString(), second.toString()), groups.keys)
        assertTrue(groups.getValue(OPERATION.toString()).committed)
        assertEquals("Game", groups.getValue(OPERATION.toString()).title)
        assertFalse(groups.getValue(second.toString()).committed)
        assertEquals("Other", groups.getValue(second.toString()).title)
    }

    @Test fun aDoneNameCoversOnlyItsOwnFolderTree() = runBlocking {
        val discs = FolderEntry("content://roms/psx/discs", "discs", DOCUMENT_DIRECTORY_MIME)
        val backup = FolderEntry("content://roms/backup", "backup", DOCUMENT_DIRECTORY_MIME)
        fun at(folder: FolderEntry, name: String) = FolderEntry("${folder.documentUri}/$name", name, "application/octet-stream")
        val marker = at(system, localRemovalDoneName(OPERATION, "Game.m3u"))
        val nested = at(discs, localRemovalHoldingName(OPERATION, "Game (Disc 2).chd"))
        val copied = at(backup, localRemovalHoldingName(OPERATION, "Game (Disc 1).chd"))
        val scan = scanFolderTree(root) { folder ->
            when (folder) {
                root -> listOf(system, backup)
                system -> listOf(marker, discs)
                discs -> listOf(nested)
                backup -> listOf(copied)
                else -> emptyList()
            }
        }
        assertEquals(listOf(discs.documentUri, system.documentUri, root.documentUri),
            scan.removalLeftovers.single { it.entry == nested }.folders)
        val groups = localRemovalGroups(scan.removalLeftovers)
        // The marker covers a disc in its own subfolder; the same removal's file copied elsewhere only gets its name back.
        assertEquals(setOf(marker, nested), groups.single { it.committed }.files.map { it.first.entry }.toSet())
        assertEquals(listOf(copied), groups.single { !it.committed }.files.map { it.first.entry })
    }

    @Test fun namesTooLongToMarkAreRefusedBeforeAnythingMoves() {
        val longest = "a".repeat(255 - localRemovalDoneName(OPERATION, "").length - 4) + ".bin"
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

    /** Renames as Storage does: to the holding name, and to the done name on commit. */
    private fun stage(working: MutableList<FolderEntry>, uri: String, delete: (FolderEntry) -> Boolean): LocalRemovalHold {
        val original = working.single { it.documentUri == uri }
        var held = original.copy(documentUri = "$uri-held", displayName = localRemovalHoldingName(OPERATION, original.displayName))
        working[working.indexOf(original)] = held
        return LocalRemovalHold({ true }, { working.remove(held).also { if (it) working += original } }, {
            val done = held.copy(documentUri = "$uri-done", displayName = localRemovalDoneName(OPERATION, original.displayName))
            working[working.indexOf(held)] = done
            held = done
            true
        }, { delete(held) })
    }

    private fun scanned(working: List<FolderEntry>): List<LocalRemovalLeftover> =
        scanFolderTree(root) { folder -> if (folder == root) listOf(system) else working }.removalLeftovers

    private companion object {
        val OPERATION: UUID = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e")
    }

    private fun dir(name: String) = FolderEntry("content://roms/$name", name, DOCUMENT_DIRECTORY_MIME)
    private fun file(name: String, text: String? = null) = FolderEntry("content://roms/psx/$name", name, "application/octet-stream", text)
}
