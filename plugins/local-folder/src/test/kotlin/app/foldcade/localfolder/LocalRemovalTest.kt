package app.foldcade.localfolder

import app.foldcade.api.plugin.GameQuery
import app.foldcade.api.plugin.PluginException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
        val result = backend.removeFiles(game, files, { true }, hold = { uri ->
            moved += uri
            LocalRemovalHold({ true }, { error("Unexpected rollback") }) {
                assertEquals(files, moved)
                true
            }
        }, delete = { error("Unlink of original file") })
        assertEquals(LocalRemoval(files), result)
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
                LocalRemovalHold(moved.ready, { false }, moved.delete)
            }
        }, delete = { throw AssertionError("Unlink of original file") })

        assertEquals(LocalRemoval(emptyList(), LocalRemoval.Leftovers.Rollback), result)
        assertEquals(setOf(LOCAL_REMOVAL_PREFIX + cue.displayName, bin.displayName), working.map { it.displayName }.toSet())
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

        assertEquals(LocalRemoval(listOf(list.documentUri, other.documentUri), LocalRemoval.Leftovers.Cleanup), result)
        assertEquals(setOf(unrelated.displayName, LOCAL_REMOVAL_PREFIX + cue.displayName, LOCAL_REMOVAL_PREFIX + bin.displayName),
            working.map { it.displayName }.toSet())
        assertEquals(FolderRescan.Changed, backend.rescan())
        assertEquals(unrelated.documentUri, backend.listGames("playstation", GameQuery()).games.single().remoteKey)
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

    private fun stage(working: MutableList<FolderEntry>, uri: String, delete: (FolderEntry) -> Boolean): LocalRemovalHold {
        val original = working.single { it.documentUri == uri }
        val held = original.copy(documentUri = "$uri-held", displayName = LOCAL_REMOVAL_PREFIX + original.displayName)
        working[working.indexOf(original)] = held
        return LocalRemovalHold({ true }, { working.remove(held).also { if (it) working += original } }, { delete(held) })
    }

    private fun dir(name: String) = FolderEntry("content://roms/$name", name, DOCUMENT_DIRECTORY_MIME)
    private fun file(name: String, text: String? = null) = FolderEntry("content://roms/psx/$name", name, "application/octet-stream", text)
}
