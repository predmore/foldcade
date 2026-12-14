package app.foldcade

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Test

class StartUriGrantTest {
    private val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
    private val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private val prefix = Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
    private val folders = "app.foldcade.debug.romm.folders"
    private val cache = "app.foldcade.debug.romm.cache"
    private val library = "app.foldcade.debug.library"
    private val ours = setOf(folders, cache, library)
    private val tree = "content://$folders/tree/romm-media%2Fservers%2Fabc%2Froms%2F67"
    private val game = "$tree/document/romm-media%2Fservers%2Fabc%2Froms%2F67%2FGame.nup"

    @Test
    fun aRommDownloadInItsFolderGrantsTheFileAndTheFolderItsStartGrants() {
        val start = read or prefix or Intent.FLAG_ACTIVITY_NEW_TASK
        assertEquals(
            listOf(StartUriGrant(game, read), StartUriGrant(tree, read or prefix)),
            startUriGrants(game, listOf(tree), start, ours),
        )
    }

    @Test
    fun theGameActivityMarkIsNeverGrantedBeyondTheActivity() {
        val mark = "content://$cache/game-activity/3f0c"
        assertEquals(
            listOf(StartUriGrant(game, read), StartUriGrant(tree, read or prefix)),
            startUriGrants(game, listOf(tree, mark), read or prefix, ours),
        )
        // With no folder, the mark rides with no prefix flag, and still gets nothing.
        val file = "content://$cache/romm-media/roms/35/Game.nsp"
        assertEquals(listOf(StartUriGrant(file, read)), startUriGrants(file, listOf(mark), read, ours))
    }

    @Test
    fun writeIsGrantedOnlyWhenTheStartWrites() {
        assertEquals(
            listOf(StartUriGrant(game, read or write), StartUriGrant(tree, read or write or prefix)),
            startUriGrants(game, listOf(tree), read or write or prefix, ours),
        )
    }

    @Test
    fun aTreeIsGrantedOnlyWithThePrefixFlagTheStartCarries() {
        assertEquals(listOf(StartUriGrant(game, read)), startUriGrants(game, listOf(tree), read, ours))
    }

    @Test
    fun anotherAppsUriIsNeverGranted() {
        val safTree = "content://com.android.externalstorage.documents/tree/primary%3AROMs"
        val cue = "$safTree/document/primary%3AROMs%2Fps1%2FGame.cue"
        assertEquals(emptyList<StartUriGrant>(), startUriGrants(cue, listOf(safTree), read or prefix, ours))
        // The release build's provider is not the debug build's, and a lookalike authority is not ours.
        val release = "content://app.foldcade.romm.folders/tree/a/document/a%2Fb"
        assertEquals(emptyList<StartUriGrant>(), startUriGrants(release, emptyList(), read, ours))
        assertEquals(emptyList<StartUriGrant>(), startUriGrants("content://$folders.evil/x", emptyList(), read, ours))
        assertEquals(emptyList<StartUriGrant>(), startUriGrants("file:///sdcard/ROMs/Game.nsp", emptyList(), read, ours))
        assertEquals(emptyList<StartUriGrant>(), startUriGrants("/storage/emulated/0/Game + Update.nup", emptyList(), 0, ours))
    }

    @Test
    fun aFoundFoldersCueSheetGrantsItsTree() {
        val found = "content://$library/tree/primary%3AROMs"
        val cue = "$found/document/primary%3AROMs%2Fps1%2FGame.cue"
        assertEquals(
            listOf(StartUriGrant(cue, read), StartUriGrant(found, read or prefix)),
            startUriGrants(cue, listOf(found), read or prefix, ours),
        )
    }

    @Test
    fun aStartWithNoReadGrantGrantsNothing() {
        assertEquals(emptyList<StartUriGrant>(), startUriGrants(game, listOf(tree), Intent.FLAG_ACTIVITY_NEW_TASK, ours))
        assertEquals(emptyList<StartUriGrant>(), startUriGrants(null, emptyList(), read, ours))
    }
}
