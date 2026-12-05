package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.language.TileActivity
import app.foldcade.api.plugin.MemoryCredentialStore
import app.foldcade.host.PluginHost
import app.foldcade.language.Copy
import app.foldcade.language.Effect
import app.foldcade.language.HeroSubject
import app.foldcade.language.FindCopy
import app.foldcade.language.FindFilterKind
import app.foldcade.language.findResults
import app.foldcade.language.GridStrip
import app.foldcade.language.HomeGrid
import app.foldcade.language.HomeKeys
import app.foldcade.language.HostScreen
import app.foldcade.language.KeyCap
import app.foldcade.language.KeyboardLayout
import app.foldcade.language.LaunchableApp
import app.foldcade.language.Meaning
import app.foldcade.language.PanelLevel
import app.foldcade.language.Row
import app.foldcade.language.panelRows
import app.foldcade.language.tileBlock
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Find over the grid: Select opens it, a few letters find a game, and Show on Home goes to it. */
class FindFlowTest {
    @Test
    fun selectOpensFindAndClosesItWithTheGridAsItWas() {
        val shell = shell()
        val before = shell.model.focus
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        assertNotNull(shell.find)
        assertEquals(HomeKeys.Finding, shell.homeKeys())
        assertTrue(shell.holdsCommandCenter())
        assertFalse(shell.atRest())
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        assertNull(shell.find)
        assertEquals(before, shell.model.focus)
        assertEquals(HomeKeys.Idle, shell.homeKeys())
    }

    @Test
    fun aFewLettersFindAGameAndAOpensIt() {
        val shell = shell()
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        type(shell, "puz")
        val find = shell.find!!
        assertEquals("puz", find.query.lowercase())
        assertEquals("Puzzle", find.results.first().title)
        // The top screen shows the best result while the keys have the D-pad.
        assertEquals("Puzzle", shell.focusedGame()?.title)
        // Start goes to the results, on the best one, where A, X and Y mean what they do on a tile.
        // The keys' own hints while typing; the results' only once they have the D-pad.
        assertEquals(FindCopy.clear, shell.findHints()!!.last().label)
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        assertTrue(find.onResults)
        assertEquals(HomeKeys.FindResults, shell.homeKeys())
        assertEquals(Copy.hintOptions, shell.findHints()!!.first { it.label == Copy.hintOptions }.label)
        // Start lands on the best result, which is the first in the strip: the strip is the ranking.
        assertEquals(0, find.index)
        assertEquals(findResults(find.results, "puz", find.filters[find.filter]), find.results)
        val launch = shell.onMeaning(Meaning.ActivateBottom, HostScreen.Bottom)
        assertEquals(Effect.Launch(shell.model.focus.cellIndex, elsewhere = true), launch)
        assertEquals("Puzzle", shell.focusedGame()?.title)
        shell.closeFindAfterLaunch()
        assertNull(shell.find)
    }

    @Test
    fun aGameThatDownloadsFirstLandsTheRingOnItsTile() {
        // Thor 2026-10-22: Find closed onto the grid it was opened over, so nothing showed the download.
        val shell = shell()
        val before = shell.model.focus
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        type(shell, "drift")
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        shell.onMeaning(Meaning.ActivateBottom, HostScreen.Bottom)
        // The activity marks the download before Find closes.
        assertTrue(shell.beginDownload("local-folder", "drift"))
        shell.closeFindAfterLaunch()
        assertNull(shell.find)
        assertEquals("Drift", shell.focusedGame()?.title)
        assertTrue(shell.isDownloading(shell.focusedGame()?.id))
        assertFalse(before == shell.model.focus)
        // Quietly: no burst and no sound, since the launch already cued.
        assertEquals(0, shell.revealPulse)
    }

    @Test
    fun aSaveRestoreAfterFindLandsTheRingOnItsTile() {
        // Thor #447: Try again on the restore stop, after Find had closed, showed no progress anywhere.
        val shell = shell()
        val before = shell.model.focus
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        type(shell, "drift")
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        shell.onMeaning(Meaning.ActivateBottom, HostScreen.Bottom)
        // The activity arms the reveal for the launched game, then Find closes.
        shell.armRestoreReveal(shell.focusedGame()!!.id)
        shell.closeFindAfterLaunch()
        assertEquals(before, shell.model.focus)
        val drift = Game(backendId = "local-folder", remoteKey = "drift", platformId = "nintendo-3ds", availability = Availability.LocalOnly, label = "Drift")
        shell.noteStorageSaveRestoring(drift, restoring = true)
        assertEquals("Drift", shell.focusedGame()?.title)
        assertEquals(TileActivity.RestoringSave, shell.activity[shell.focusedGame()!!.id])
        assertEquals(0, shell.revealPulse)
        shell.noteStorageSaveRestoring(drift, restoring = false)
        assertNull(shell.activity[shell.focusedGame()!!.id])
    }

    @Test
    fun aSaveRestoreAfterThePlayerMovedOnLeavesTheRing() {
        // Review #483: a restore that starts after a download must not undo where the player went meanwhile.
        val shell = shell()
        val drift = Game(backendId = "local-folder", remoteKey = "drift", platformId = "nintendo-3ds", availability = Availability.LocalOnly, label = "Drift")
        shell.armRestoreReveal(app.foldcade.language.homeGameId("local-folder", "drift"))
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        assertNotNull(shell.find)
        shell.noteStorageSaveRestoring(drift, restoring = true)
        assertNotNull(shell.find)
        assertEquals(TileActivity.RestoringSave, shell.activity[app.foldcade.language.homeGameId("local-folder", "drift")])
    }

    @Test
    fun aSaveRestoreAfterATapLeavesTheRing() {
        // Review #483: a tap on another tile also means the player moved on.
        val shell = shell()
        val drift = Game(backendId = "local-folder", remoteKey = "drift", platformId = "nintendo-3ds", availability = Availability.LocalOnly, label = "Drift")
        shell.armRestoreReveal(app.foldcade.language.homeGameId("local-folder", "drift"))
        val other = if (shell.model.focus.cellIndex == 0) 1 else 0
        shell.touchCell(other, HostScreen.Bottom)
        val tapped = shell.model.focus
        assertFalse(shell.focusedGame()?.title == "Drift")
        shell.noteStorageSaveRestoring(drift, restoring = true)
        assertEquals(tapped, shell.model.focus)
    }

    @Test
    fun aSaveRestoreNeverMovesTheRingUnderASaveChoice() {
        // Review #483: a save screen that opened on its own after Try again takes every key; the ring stays.
        val shell = shell()
        val before = shell.model.focus
        shell.armRestoreReveal(app.foldcade.language.homeGameId("local-folder", "drift"))
        shell.showSaveConflictPreview()
        assertNotNull(shell.model.saveConflict)
        val drift = Game(backendId = "local-folder", remoteKey = "drift", platformId = "nintendo-3ds", availability = Availability.LocalOnly, label = "Drift")
        shell.noteStorageSaveRestoring(drift, restoring = true)
        assertEquals(before, shell.model.focus)
    }

    @Test
    fun aSaveRestoreNeverMovesTheRingUnderADialog() {
        val shell = shell()
        val before = shell.model.focus
        shell.armRestoreReveal(app.foldcade.language.homeGameId("local-folder", "drift"))
        assertTrue(shell.present(app.foldcade.language.signInAgainPrompt()))
        val drift = Game(backendId = "local-folder", remoteKey = "drift", platformId = "nintendo-3ds", availability = Availability.LocalOnly, label = "Drift")
        shell.noteStorageSaveRestoring(drift, restoring = true)
        assertEquals(before, shell.model.focus)
    }

    @Test
    fun upFromTheTopRowReachesTheResultsAndDownComesBack() {
        val shell = shell()
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        val find = shell.find!!
        // From G, up to the number row, then past it.
        repeat(3) { shell.onMeaning(Meaning.MoveUp, HostScreen.Bottom) }
        assertTrue(find.onResults)
        shell.onMeaning(Meaning.MoveRight, HostScreen.Bottom)
        assertEquals(1, find.index)
        shell.onMeaning(Meaning.MoveDown, HostScreen.Bottom)
        assertFalse(find.onResults)
        assertEquals(HomeKeys.Finding, shell.homeKeys())
    }

    @Test
    fun bClearsTheQueryThenCloses() {
        val shell = shell()
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        type(shell, "dr")
        shell.onMeaning(Meaning.Back, HostScreen.Bottom)
        assertEquals("", shell.find?.query)
        shell.onMeaning(Meaning.Back, HostScreen.Bottom)
        assertNull(shell.find)
    }

    @Test
    fun theTriggersStepTheFiltersRoundTheEnds() {
        val shell = shell()
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        val find = shell.find!!
        val kinds = find.filters.map { it.kind }
        assertEquals(FindFilterKind.All, kinds.first())
        assertTrue(FindFilterKind.Apps in kinds && FindFilterKind.Platform in kinds)
        shell.onMeaning(Meaning.LetterForward, HostScreen.Bottom)
        assertEquals(FindFilterKind.Games, find.filters[find.filter].kind)
        assertTrue(find.results.none { it.title == "Notes" })
        shell.onMeaning(Meaning.LetterBackward, HostScreen.Bottom)
        shell.onMeaning(Meaning.LetterBackward, HostScreen.Bottom)
        assertEquals(find.filters.lastIndex, find.filter)
    }

    @Test
    fun yOnAResultOffersShowOnHomeFirstAndItOpensTheFolderOnTheGame() {
        val shell = shell()
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        type(shell, "drift")
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        val panel = shell.model.panel!!
        assertEquals(PanelLevel.Actions, panel.level)
        val rows = panelRows(panel, shell.model)
        // Show on Home leads the rows under the tiles.
        assertEquals(Row.ShowOnHome, rows.drop(tileBlock(rows).count()).first())
        // Find has no spot to take a game off, so no Remove; Hide is offered.
        assertTrue(Row.MoveTile !in rows && Row.RemoveTile !in rows && Row.Hide in rows)
        // Y then Select: Show on Home.
        shell.onMeaning(Meaning.View, HostScreen.Top)
        assertNull(shell.find)
        assertNull(shell.model.panel)
        assertEquals("Drift", shell.focusedGame()?.title)
        assertEquals(1, shell.revealPulse)
        // Inside the 3DS folder; B goes back to the folder's tile on the root.
        shell.onMeaning(Meaning.Back, HostScreen.Bottom)
        assertEquals("Nintendo 3DS", shell.focusedGame()?.title)
    }

    @Test
    fun theBurstWaitsForTheGridThatComesBackAndPlaysOnce() {
        // Review r1: the grid's ring was drawn afresh after Find closed, and took the landing as already seen.
        val shell = shell()
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        type(shell, "drift")
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        shell.onMeaning(Meaning.View, HostScreen.Top)
        // The first ring drawn after the landing bursts; any ring drawn later, as after a game, does not.
        assertTrue(shell.takeRevealBurst())
        assertFalse(shell.takeRevealBurst())
    }

    @Test
    fun aCollectionLooksInFindAsItDoesOnHome() {
        // Review r1: Find drew a collection with its saved glyph alone, not its coloured card.
        val shell = shell()
        focus(shell, titles(shell).indexOf("Nintendo 3DS"))
        shell.onMeaning(Meaning.Activate, HostScreen.Bottom)
        focus(shell, titles(shell).indexOf("Drift"))
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        choose(shell, Row.AddToCollection)
        choose(shell, Row.NewCollection)
        // Done keeps the name it was given, Collection 1. Back closes Add to, which came back ticked, then the folder.
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        assertNotNull(shell.model.panel)
        repeat(3) { if (shell.model.panel != null) shell.onMeaning(Meaning.Back, HostScreen.Bottom) }
        assertNull(shell.model.panel)
        shell.onMeaning(Meaning.Back, HostScreen.Bottom)
        val name = "${Copy.collection} 1"
        val onHome = shell.homeFace(titles(shell).indexOf(name))!!.mark
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        type(shell, "collection")
        val found = shell.find!!.results.first()
        assertEquals(name, found.title)
        assertEquals(onHome, found.mark)
        assertEquals(onHome, (shell.focusedHero() as HeroSubject.Folder).folder.mark)
    }

    /** Runs [row] in the open Y menu by walking to it. */
    private fun choose(shell: ShellController, row: Row) {
        val at = panelRows(shell.model.panel!!, shell.model).indexOf(row)
        assertTrue(at >= 0)
        walkPanelTo(shell, at, HostScreen.Top)
        shell.onMeaning(Meaning.Activate, HostScreen.Top)
    }

    @Test
    fun aHiddenGameIsFoundAndShowBringsItBack() {
        val shell = shell()
        // Hide Puzzle from inside its folder.
        val folder = titles(shell).indexOf("Nintendo 3DS")
        focus(shell, folder)
        shell.onMeaning(Meaning.Activate, HostScreen.Bottom)
        focus(shell, titles(shell).indexOf("Puzzle"))
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        choose(shell, Row.Hide)
        assertFalse("Puzzle" in titles(shell))
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        type(shell, "puzzle")
        val found = shell.find!!.results.first()
        assertEquals("Puzzle", found.title)
        assertTrue(found.hidden)
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        val rows = panelRows(shell.model.panel!!, shell.model)
        assertTrue(Row.ShowOnHome !in rows)
        assertTrue(Row.ShowHidden in rows)
        assertTrue(Row.Hide !in rows)
        shell.onMeaning(Meaning.Options, HostScreen.Top)
        // Find stays open, now on a game that is back on Home.
        assertFalse(shell.find!!.results.first().hidden)
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        assertEquals(Row.ShowOnHome, panelRows(shell.model.panel!!, shell.model).let { it.drop(tileBlock(it).count()).first() })
    }

    @Test
    fun anOpenMenuKeepsItsGameWhenTheResultsReorder() {
        // Review r1: unhiding a game moved it up the list, and the menu went on to the game now at its old place.
        val shell = shell()
        hide(shell, "Drift")
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        val find = shell.find!!
        val drift = find.results.indexOfFirst { it.title == "Drift" }
        assertEquals(find.results.lastIndex, drift)
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        repeat(drift) { shell.onMeaning(Meaning.MoveRight, HostScreen.Bottom) }
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        val game = shell.model.tileActions?.game
        assertEquals("Drift", find.subject?.title)
        // Add to, then Home: that brings Drift back, which sorts it among the games on Home.
        choose(shell, Row.AddToCollection)
        assertEquals(PanelLevel.Collections, shell.model.panel?.level)
        shell.onMeaning(Meaning.Activate, HostScreen.Top)
        assertFalse(find.results.first { it.title == "Drift" }.hidden)
        assertTrue(find.results.indexOfFirst { it.title == "Drift" } < drift)
        assertEquals(game, shell.model.tileActions?.game)
        assertTrue(shell.model.tileActions?.collections?.first()?.member == true)
        // The focus went with it, so the menu closing leaves the ring on Drift.
        shell.onMeaning(Meaning.Back, HostScreen.Top)
        shell.onMeaning(Meaning.Back, HostScreen.Top)
        assertEquals("Drift", find.subject?.title)
    }

    @Test
    fun anOpenMenuKeepsItsGameWhenItsFilterGoes() {
        val shell = shell()
        hide(shell, "Drift")
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        val find = shell.find!!
        while (find.filters[find.filter].kind != FindFilterKind.Hidden) shell.onMeaning(Meaning.LetterForward, HostScreen.Bottom)
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        val game = shell.model.tileActions?.game
        choose(shell, Row.AddToCollection)
        shell.onMeaning(Meaning.Activate, HostScreen.Top)
        // Back on Home, Drift is no longer hidden, so the Hidden filter has nothing left and goes,
        // and Find falls back to All. The menu still names Drift.
        assertEquals(FindFilterKind.All, find.filters[find.filter].kind)
        assertTrue(find.filters.none { it.kind == FindFilterKind.Hidden })
        assertEquals(game, shell.model.tileActions?.game)
        assertTrue(shell.model.tileActions?.collections?.first()?.member == true)
    }

    @Test
    fun anOpenMenuKeepsItsGameWhenItLeavesTheFilteredResults() {
        // Review r2: Drift left the Hidden results when Favorites brought it back, and the menu went on to Puzzle.
        val shell = shell()
        hide(shell, "Drift")
        hide(shell, "Puzzle")
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        val find = shell.find!!
        while (find.filters[find.filter].kind != FindFilterKind.Hidden) shell.onMeaning(Meaning.LetterForward, HostScreen.Bottom)
        assertEquals(listOf("Drift", "Puzzle"), find.results.map { it.title })
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        val drift = shell.model.tileActions?.game
        choose(shell, Row.AddToCollection)
        shell.onMeaning(Meaning.Activate, HostScreen.Top)
        assertEquals(listOf("Puzzle"), find.results.map { it.title })
        assertEquals(drift, shell.model.tileActions?.game)
        // The menu's header and the top screen name it still.
        assertEquals("Drift", (shell.focusedHero() as HeroSubject.Item).item.title)
        assertTrue(shell.model.tileActions?.collections?.first()?.member == true)
        // Favorites again takes Drift out of it, and leaves Puzzle hidden and alone.
        shell.onMeaning(Meaning.Activate, HostScreen.Top)
        assertEquals(drift, shell.model.tileActions?.game)
        assertFalse(shell.model.tileActions?.collections?.first()?.member == true)
        assertTrue(find.results.single().hidden)
    }

    @Test
    fun anOpenMenuKeepsItsGameWhenTheResultsEmpty() {
        val shell = shell()
        hide(shell, "Drift")
        hide(shell, "Puzzle")
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        val find = shell.find!!
        while (find.filters[find.filter].kind != FindFilterKind.Hidden) shell.onMeaning(Meaning.LetterForward, HostScreen.Bottom)
        type(shell, "dri")
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        val drift = shell.model.tileActions?.game
        choose(shell, Row.AddToCollection)
        shell.onMeaning(Meaning.Activate, HostScreen.Top)
        assertTrue(find.results.isEmpty())
        assertEquals(PanelLevel.Collections, shell.model.panel?.level)
        assertEquals(drift, shell.model.tileActions?.game)
        assertTrue(shell.model.tileActions?.collections?.first()?.member == true)
    }

    @Test
    fun artFromFindShowsTheGameOnHomeThenOpensThePicker() {
        val shell = shell()
        shell.setArtKeySaved(true)
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        type(shell, "drift")
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        choose(shell, Row.ChooseArt)
        assertNull(shell.find)
        assertEquals("Drift", shell.focusedGame()?.title)
        assertEquals(shell.focusedGame()?.id, shell.artPicker?.gameId)
        // It landed in the game's folder, as Show on Home does.
        assertEquals("Drift", shell.homeFace(shell.model.focus.cellIndex)?.title)
        assertFalse(shell.homeAllOpen())
    }

    @Test
    fun artFromFindForAGameNotOnHomeOpensThePickerFromAll() {
        val shell = shell()
        shell.setArtKeySaved(true)
        hide(shell, "Drift")
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        type(shell, "drift")
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        choose(shell, Row.ChooseArt)
        assertNull(shell.find)
        assertTrue(shell.homeAllOpen())
        assertEquals("Drift", shell.focusedGame()?.title)
        assertEquals(shell.focusedGame()?.id, shell.artPicker?.gameId)
    }

    /** Hides [title] from inside its folder, with Y then X. */
    private fun hide(shell: ShellController, title: String) {
        focus(shell, titles(shell).indexOf("Nintendo 3DS"))
        shell.onMeaning(Meaning.Activate, HostScreen.Bottom)
        focus(shell, titles(shell).indexOf(title))
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        choose(shell, Row.Hide)
        shell.onMeaning(Meaning.Back, HostScreen.Bottom)
    }

    @Test
    fun aOnAFolderResultOpensIt() {
        val shell = shell()
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        type(shell, "nintendo")
        val find = shell.find!!
        assertEquals("Nintendo 3DS", find.results.first().title)
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        assertNull(shell.onMeaning(Meaning.Activate, HostScreen.Bottom))
        assertNull(shell.find)
        assertTrue(titles(shell).containsAll(listOf("Drift", "Puzzle")))
    }

    @Test
    fun allOffersShowOnHomeForAGameOnHome() {
        val shell = shell()
        shell.openHomeAll()
        val drift = titles(shell).indexOf("Drift")
        focus(shell, drift)
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        assertEquals(Row.ShowOnHome, panelRows(shell.model.panel!!, shell.model).let { it.drop(tileBlock(it).count()).first() })
        shell.onMeaning(Meaning.View, HostScreen.Top)
        assertFalse(shell.homeAllOpen())
        assertEquals("Drift", shell.focusedGame()?.title)
    }

    @Test
    fun findOpensOverHiddenToo() {
        val shell = shell()
        shell.showHomeGrid(HomeGrid.Hidden)
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        assertEquals(HomeKeys.Finding, shell.homeKeys())
        type(shell, "puz")
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        shell.onMeaning(Meaning.View, HostScreen.Top)
        // Show on Home leaves Hidden for Home.
        assertEquals(HomeGrid.StandIns, shell.model.homeGrid)
        assertEquals("Puzzle", shell.focusedGame()?.title)
    }

    @Test
    fun aDrawerOpenedOverFindsMenuLeavesFind() {
        val shell = shell()
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        type(shell, "drift")
        shell.onMeaning(Meaning.Done, HostScreen.Bottom)
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        // B closes the menu and Find is still there, on its results.
        shell.onMeaning(Meaning.Back, HostScreen.Top)
        assertTrue(shell.find!!.onResults)
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        shell.onMeaning(Meaning.RightPanel, HostScreen.Top)
        assertNull(shell.find)
    }

    @Test
    fun nothingElseOpensFindWhileATileIsLifted() {
        val shell = shell()
        shell.pickUpHome(1)
        shell.onMeaning(Meaning.View, HostScreen.Bottom)
        assertNull(shell.find)
    }

    /** Types [text] by tapping each key, as a finger on the keyboard would. */
    private fun type(shell: ShellController, text: String) {
        for (char in text) shell.tapFind(KeyboardLayout.find(KeyCap.Glyph(char.lowercaseChar())))
    }

    private fun focus(shell: ShellController, index: Int) {
        val at = shell.model.focus.cellIndex
        val columns = GridStrip.column(index) - GridStrip.column(at)
        repeat(maxOf(columns, 0)) { shell.onMeaning(Meaning.MoveRight, HostScreen.Bottom) }
        repeat(maxOf(-columns, 0)) { shell.onMeaning(Meaning.MoveLeft, HostScreen.Bottom) }
        val rows = GridStrip.row(index) - GridStrip.row(shell.model.focus.cellIndex)
        repeat(maxOf(rows, 0)) { shell.onMeaning(Meaning.MoveDown, HostScreen.Bottom) }
        repeat(maxOf(-rows, 0)) { shell.onMeaning(Meaning.MoveUp, HostScreen.Bottom) }
        assertEquals(index, shell.model.focus.cellIndex)
    }

    private fun titles(shell: ShellController): List<String> =
        List(shell.model.count) { index -> shell.homeFace(index)?.title.orEmpty() }

    private fun entry(key: String, title: String, platformId: String): GridEntry = GridEntry(
        id = key,
        title = title,
        shortText = platformId,
        platformId = platformId,
        availabilityLabel = null,
        occupiesBothDisplays = false,
        game = Game(backendId = "local-folder", remoteKey = key, platformId = platformId, availability = Availability.LocalOnly, label = title),
    )

    private fun shell(): ShellController {
        val shell = ShellController(SessionStore(MemoryPrefs()), PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()))
        shell.setInstalledApps(listOf(LaunchableApp("com.example.notes", "Notes", systemGame = false)), emptySet())
        shell.ingestLibrary("local-folder", listOf(entry("puzzle", "Puzzle", "nintendo-3ds"), entry("drift", "Drift", "nintendo-3ds")), emptyList())
        return shell
    }
}
