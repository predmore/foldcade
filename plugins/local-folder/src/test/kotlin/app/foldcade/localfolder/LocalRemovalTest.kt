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

    @Test fun playlistNamesAllDiscsAndTrackFilesAndRemovesTheEntryLast() = runBlocking {
        val backend = backend { listOf(list, cue, bin, other) }
        val game = backend.listGames("playstation", GameQuery()).games.single()
        val files = backend.mediaScan()!!.removalFiles.getValue(game.remoteKey)
        assertEquals(listOf(list, cue, bin, other).map { it.documentUri }, files)
        val removed = backend.removeFiles(game, files, { true }, { true })
        assertEquals(files.reversed(), removed)
    }

    @Test fun refusalChecksAllFilesBeforeRemovingAnyAndDetectsChangedDescriptors() = runBlocking {
        var cueBody = cue
        val backend = backend { listOf(cueBody, bin, other) }
        val game = backend.listGames("playstation", GameQuery()).games.first { it.remoteKey == cue.documentUri }
        val files = backend.mediaScan()!!.removalFiles.getValue(game.remoteKey)
        var deletes = 0
        suspend fun remove(writable: (String) -> Boolean): Boolean = try {
            backend.removeFiles(game, files, writable) { deletes++; true }
            false
        } catch (_: PluginException.Unavailable) { true }
        assertTrue(remove { it == cue.documentUri })
        cueBody = cue.copy(text = "FILE \"Missing.bin\" BINARY")
        assertTrue(remove { true })
        assertEquals(0, deletes)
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
    private fun dir(name: String) = FolderEntry("content://roms/$name", name, DOCUMENT_DIRECTORY_MIME)
    private fun file(name: String, text: String? = null) = FolderEntry("content://roms/psx/$name", name, "application/octet-stream", text)
}
