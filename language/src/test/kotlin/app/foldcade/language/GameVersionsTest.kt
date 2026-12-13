package app.foldcade.language

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameVersionsTest {
    private val model = PickerModel(count = 3, rowsPerPage = 1)

    // "é" composed in one name and decomposed in the other, as a library listing can give them.
    private val first = GameVersion(11, "Caf\u00e9 Quest (3.0.0).nup", 4_200_000_000, selected = true, downloaded = true)
    private val second = GameVersion(12, "Cafe\u0301 Quest [0100ABCD00000000][v655360].nup", 4_300_000_000, selected = false)
    private val pack = GameVersion(21, "Caf\u00e9 Quest - Extra Pack.nup", 900_000_000, selected = true)
    private val bonus = GameVersion(22, "Caf\u00e9 Quest - Bonus Outfits.nup", 0, selected = false, downloaded = true)

    private fun tile(versions: List<GameVersion> = listOf(first, second), dlc: List<GameVersion> = listOf(pack, bonus)) =
        TileActions(game = "game", about = true, versions = versions, dlc = dlc)

    private fun menu(tile: TileActions = tile()): PickerModel {
        val rows = actionRows(tile)
        return model.copy(tileActions = tile, panel = SidePanel(Side.Tile, HostScreen.Top, PanelLevel.Actions, rows.indexOf(Row.ChooseVersion), GridFocus(cellIndex = 2)))
    }

    @Test fun namesKeepOnlyWhatTellsThemApartAcrossUnicodeForms() {
        assertEquals(mapOf(11L to "(3.0.0)", 12L to "[0100ABCD00000000][v655360]"), gameFileLabels(listOf(first, second)))
        assertEquals("3.0.0", versionValue(tile()))
    }

    @Test fun theOtherScreenNamesEachFileOnceAndKeepsTheExactNameOnlyWhereTheTitleIsFoldcades() {
        val unnamed = pack.copy(fileName = "Cafe Quest [DLC][0100ABCD0000D001].nsp")
        val named = bonus.copy(fileName = "Café Quest - Star Course [0100ABCD0000D002][v0].nsp")
        val game = tile(dlc = listOf(unnamed, named))
        assertEquals("Add-on 1", dlcLabel(game, unnamed.id))
        assertEquals("Star Course", dlcLabel(game, named.id))
        assertEquals("Build 655360", versionLabel(game, second.id))
        val list = reduce(menu(game), Meaning.Activate).first
        // A build-only label keeps the source filename so the player can identify the file.
        assertEquals(GameFileDetail("3.0.0 · Plays next", "4.2 GB · Downloaded", true), list.gameFileDetail())
        val other = reduce(list, Meaning.MoveDown).first.gameFileDetail()!!
        assertEquals(GameFileDetail("Build 655360", "4.3 GB · Not downloaded", false,
            fileName = "Café Quest [0100ABCD00000000][v655360].nup"), other)
        // A DLC's own words are its title. "Add-on 1" is Foldcade's, so its exact name stays beside it.
        val packs = reduce(reduce(back(list), Meaning.MoveDown).first, Meaning.Activate).first
        val addOn = packs.gameFileDetail()!!
        assertEquals("Add-on 1", addOn.dlcTitle)
        assertEquals(unnamed.fileName, addOn.fileName)
        val course = reduce(packs, Meaning.MoveDown).first.gameFileDetail()!!
        assertEquals("Star Course", course.dlcTitle)
        assertNull(course.fileName)
        // Shortened twins keep their exact name beside the id that tells them apart; whole-name twins already say it.
        val twin = pack.copy(id = 23)
        assertTrue(exactNameShown(twin, dlcLabel(tile(dlc = listOf(pack, twin)), twin.id)))
        val copy = first.copy(id = 32, selected = false)
        assertFalse(exactNameShown(copy, versionLabel(tile(versions = listOf(first, copy)), copy.id)))
    }

    private fun back(model: PickerModel) = reduce(model, Meaning.Back).first

    @Test fun namesCutOnlyAtAWordOrABracket() {
        fun file(id: Long, name: String) = GameVersion(id, name, 0, false)
        assertEquals(mapOf(1L to "v1.0", 2L to "v1.1"), gameFileLabels(listOf(file(1, "Game v1.0.nsp"), file(2, "Game v1.1.nsp"))))
        assertEquals(mapOf(1L to "[v0]", 2L to "[v65536]"), gameFileLabels(listOf(file(1, "Game[0100][v0].nsp"), file(2, "Game[0100][v65536].nsp"))))
        assertEquals(mapOf(1L to "(v1.0)", 2L to "(v1.1)"),
            gameFileLabels(listOf(file(1, "Game (v1.0) (World).zip"), file(2, "Game (v1.1) (World).zip"))))
        // One name inside the other: nothing shared to drop but the extension.
        assertEquals(mapOf(1L to "Game", 2L to "Game (v2)"), gameFileLabels(listOf(file(1, "Game.nsp"), file(2, "Game (v2).nsp"))))
        // Different extensions stay: they are part of what tells the files apart.
        assertEquals(mapOf(1L to "Game.nsp", 2L to "Game.xci"), gameFileLabels(listOf(file(1, "Game.nsp"), file(2, "Game.xci"))))
    }

    @Test fun aLoneFileKeepsItsWholeName() {
        assertEquals(mapOf(21L to pack.fileName), gameFileLabels(listOf(pack)))
    }

    @Test fun dlcDropsTheGameNameItSharesWithTheVersions() {
        assertEquals("Extra Pack", dlcLabel(tile(), pack.id))
        assertEquals("Bonus Outfits", dlcLabel(tile(), bonus.id))
        assertEquals("Extra Pack", dlcLabel(tile(dlc = listOf(pack)), pack.id))
    }

    @Test fun filesWithOneNameReadApartByTheirIds() {
        val twin = pack.copy(id = 23)
        val labels = gameFileLabels(listOf(pack, twin), listOf(first, second))
        assertEquals(mapOf(21L to "Extra Pack · File 21", 23L to "Extra Pack · File 23"), labels)
        val alone = gameFileLabels(listOf(pack, twin))
        assertEquals("${pack.fileName} · File 21", alone[21L])
        assertEquals("${pack.fileName} · File 23", alone[23L])
        // A name composed one way and its twin decomposed are the same name.
        val decomposed = pack.copy(id = 24, fileName = "Cafe\u0301 Quest - Extra Pack.nup")
        assertEquals("Extra Pack · File 24", gameFileLabels(listOf(pack, decomposed), listOf(first))[24L])
        assertEquals("Caf\u00e9 Quest - Extra Pack.nup · File 24, 900 MB · Downloads on play",
            gameFileDescription(decomposed, "Extra Pack · File 24"))
    }

    @Test fun captionsSaySizeAndWhereTheFileIs() {
        assertEquals("4.2 GB · Downloaded", GameFileCopy.dlcCaption(first))
        assertEquals("4.3 GB · Not downloaded", GameFileCopy.dlcCaption(second))
        assertEquals("4.3 GB to download", GameFileCopy.versionCaption(second))
        assertEquals("900 MB · Downloads on play", GameFileCopy.dlcCaption(pack))
        assertEquals("900 MB · Couldn’t download", GameFileCopy.dlcCaption(pack.copy(downloadFailed = true)))
        assertEquals("Downloaded", GameFileCopy.dlcCaption(bonus))
        assertEquals("Not downloaded", GameFileCopy.dlcCaption(bonus.copy(downloaded = false)))
    }

    @Test fun firstPlayShowsTheWholeDownloadAndCountsOnlyEnabledPacks() {
        val remote = second.copy(extraDownloadBytes = 900_000_000)
        assertEquals("5.2 GB to download", GameFileCopy.versionCaption(remote))
        assertEquals("Downloaded · 900 MB DLC to download", GameFileCopy.versionCaption(remote.copy(downloaded = true)))
        assertEquals("Download needed", GameFileCopy.versionCaption(remote.copy(extraDownloadBytes = null)))
        assertEquals("DLC · 1 of 2 on", tile().versionIncludes())
        assertEquals("Sizes include 900 MB of DLC", tile().versionIncludes(forPlay = true))
        assertTrue(tile().dlcNote().startsWith("900 MB downloads when you play 3.0.0\n"))
        assertTrue(tile().dlcNote().contains("Applies to all versions"))
        assertFalse(tile(versions = emptyList()).dlcNote().contains("all versions"))
        assertEquals("Downloaded", GameFileCopy.versionCaption(first))
        assertEquals("1 update · DLC · 1 of 2 on", tile(versions = listOf(remote.copy(updateCount = 1), first)).versionIncludes())
        assertEquals("DLC off", tile(dlc = listOf(bonus)).versionIncludes())
        assertNull(tile(dlc = emptyList()).versionIncludes())
    }

    @Test fun menuQuotesOnlyMissingPacksForTheSelectedVersion() {
        val cached = pack.copy(downloaded = true)
        val unknown = bonus.copy(selected = true, downloaded = false)
        assertEquals("On", dlcValue(tile(dlc = listOf(cached))))
        assertTrue(tile(dlc = listOf(cached)).dlcNote().startsWith("No DLC to download for 3.0.0\n"))
        // All off downloads nothing too, and the line keeps its place so the switches never move.
        assertTrue(tile(dlc = listOf(cached.copy(selected = false))).dlcNote().startsWith("No DLC to download for 3.0.0\n"))
        assertTrue(tile(dlc = listOf(cached, unknown)).dlcNote().startsWith("DLC downloads when you play 3.0.0\n"))
        // One version alone is never named by its whole file name.
        assertEquals("No DLC to download\nTurning off DLC keeps files.", tile(versions = listOf(first), dlc = listOf(cached)).dlcNote())
        assertEquals("All on · Download needed", dlcValue(tile(dlc = listOf(cached, unknown))))
        val unchosen = tile(versions = listOf(first.copy(selected = false), second))
        assertEquals("1 of 2 on · 900 MB to download", dlcValue(unchosen))
        assertTrue(unchosen.dlcNote().startsWith("900 MB downloads when you play\n"))
        assertEquals("DLC on", tile(dlc = listOf(cached)).versionIncludes(forPlay = true))
        assertEquals("Sizes include 900 MB of DLC",
            tile(dlc = listOf(pack, bonus.copy(selected = true))).versionIncludes(forPlay = true))
    }

    @Test fun bothScreensDistinguishDownloadedGamesFromMissingExtras() {
        val last = first.copy(lastOpened = true)
        val old = second.copy(fileName = "Café Quest (2.0.0).nup", downloaded = true, extraDownloadBytes = 900_000_000L)
        val list = reduce(reduce(menu(tile(listOf(last, old))), Meaning.Activate).first, Meaning.MoveDown).first
        val row = rowText(Row.VersionFile(old.id), list)
        assertEquals("2.0.0 · Older", row.label)
        assertEquals("Downloaded · 900 MB DLC to download", row.value)
        assertEquals("4.3 GB · Downloaded · 900 MB DLC to download", list.gameFileDetail()!!.facts)
        assertEquals("7.0 GB", GameFileCopy.size(7_021_211_961L))
        val packs = reduce(reduce(menu(), Meaning.MoveDown).first, Meaning.Activate).first
        assertEquals(GameFileDetail("DLC on", "900 MB · Downloads on play", true, dlcTitle = "Extra Pack"), packs.gameFileDetail())
        val off = reduce(packs, Meaning.MoveDown).first.gameFileDetail()!!
        assertEquals("DLC off" to "Downloaded", off.state to off.facts)
    }

    @Test fun onlyAComparableOlderVersionGetsADowngradeWarning() {
        val last = first.copy(fileName = "Quest (1.10.0).nup", lastOpened = true)
        val older = second.copy(fileName = "Quest (1.9.8).nup")
        val numbered = tile(versions = listOf(last, older))
        assertTrue(numbered.versionAdvice(1)!!.warning)
        assertFalse(numbered.versionAdvice(0)!!.warning)
        assertTrue(numbered.versionAdvice(1)!!.text.contains("1.10.0"))
        assertFalse(tile().versionAdvice(1)!!.warning)
    }

    @Test fun versionAgeRemainsVisibleAfterPlayingTheOlderVersion() {
        val older = first.copy(fileName = "Quest (1.9.0).nup", lastOpened = true)
        val newer = second.copy(fileName = "Quest (1.10.0).nup")
        val game = tile(listOf(older, newer))
        val list = reduce(menu(game), Meaning.Activate).first
        assertEquals("1.9.0 · Older · Last opened", rowText(Row.VersionFile(older.id), list).label)
        assertEquals("1.10.0 · Newest", rowText(Row.VersionFile(newer.id), list).label)
        assertEquals("1.9.0 · Older · Last opened", list.gameFileDetail()!!.state)
        assertFalse(list.gameFileDetail()!!.warning)
        assertNull(reduce(reduce(list, Meaning.MoveDown).first, Meaning.Activate).first.dialog)
        val mixed = tile(listOf(older, newer.copy(fileName = "Quest (1.10).nup")))
        assertNull(mixed.versionAge(older.id))
        assertNull(mixed.versionAge(newer.id))
        assertNull(tile().versionAge(first.id))
        assertNull(tile().versionAge(second.id))
    }

    @Test fun dlcMenuSummarizesEnabledPacksAndDownloadsOnTheOtherScreen() {
        fun summary(game: TileActions) = reduce(menu(game), Meaning.MoveDown).first.gameFileDetail()
        assertEquals(GameFileDetail("DLC · 1 of 2 on", "900 MB downloads when you play 3.0.0", true), summary(tile()))
        assertEquals(GameFileDetail("DLC off", "No DLC to download for 3.0.0", false), summary(tile(dlc = listOf(bonus))))
        assertEquals(GameFileDetail("DLC on", "No DLC to download for 3.0.0", true),
            summary(tile(dlc = listOf(pack.copy(downloaded = true)))))
    }

    @Test fun gridShowsTheChosenVersionAndKeepsADowngradeVisibleUntilPlay() {
        val old = second.copy(fileName = "Café Quest (2.0.0).nup", selected = true, downloaded = true)
        val recent = first.copy(lastOpened = true, selected = false)
        val game = tile(listOf(recent, old))
        assertEquals(VersionAdvice("Version 2.0.0 · Older than 3.0.0", "3.0.0"), game.gridVersion())
        assertEquals(VersionAdvice("Version 3.0.0"), game.withVersion(first.id).gridVersion())
        assertEquals(VersionAdvice("Build 655360 · 4.3 GB to download"), tile().withVersion(second.id).gridVersion())
        assertEquals(VersionAdvice("Choose a version when you play"), tile(listOf(recent, second)).gridVersion())
        assertNull(tile(listOf(first)).gridVersion())
    }

    @Test fun versionsNumberedDifferentlyAreNeverPutInOrder() {
        // "3.0.0" and "Build 655360": no order, no number made up, only what to do about saves.
        val advice = tile().versionAdvice(1)!!
        assertFalse(advice.warning)
        assertEquals("Foldcade can’t tell which version is newer. If you have saves, choose the version they’re from.", advice.text)
        assertEquals(advice, tile().versionAdvice(0))
        val opened = tile(versions = listOf(first, second.copy(lastOpened = true)))
        assertEquals("Foldcade can’t tell which version is newer, so others may not open saves from Build 655360.",
            opened.versionAdvice(0)!!.text)
        assertFalse(opened.versionAdvice(0)!!.warning)
        // Choosing either asks nothing: there is no older one to warn about.
        val play = model.copy(tileActions = tile(versions = listOf(first.copy(selected = false), second)))
            .openVersionsForPlay(GridFocus(), HostScreen.Bottom)
        assertEquals(Effect.ChooseVersion("game", second.id, play = true), reduce(reduce(play, Meaning.MoveDown).first, Meaning.Activate).second)
        assertEquals("Change later with", GameFileCopy.playNote)
    }

    @Test fun olderVersionNeedsAnExplicitConfirmationAndStaysMarkedInTheMenu() {
        val last = first.copy(lastOpened = true)
        val old = second.copy(fileName = "Café Quest (2.0.0).nup")
        val game = tile(versions = listOf(last, old))
        val list = reduce(reduce(menu(game), Meaning.Activate).first, Meaning.MoveDown).first
        val (prompt, pick) = reduce(list, Meaning.Activate)
        assertNull(pick)
        assertEquals(DialogKind.OlderVersion, prompt.dialog!!.kind)
        assertEquals("Use older version 2.0.0?", prompt.dialog.title)
        assertEquals(listOf("Use 2.0.0", "Not now"), prompt.dialog.buttons.map { dialogButtonLabel(it, prompt.dialog.subject) })
        assertEquals(1, prompt.dialog.index)
        assertEquals(listOf(HintKey(PromptKey.DpadSides, "Move"), HintKey(PromptKey.FaceA, "Select")),
            dialogHints(prompt.dialog, FaceMap.standard()))
        assertTrue(prompt.gameFileDetail()!!.warning)
        assertEquals("2.0.0 · Older than 3.0.0 · Newer saves may not open", prompt.gameFileDetail()!!.state)
        assertEquals(list, reduce(prompt, Meaning.Back).first)
        assertNull(reduce(prompt, Meaning.Activate).second)
        val confirmed = reduce(prompt, Meaning.MoveLeft).first
        assertNull(reduce(confirmed, Meaning.Activate, repeatCount = 1).second)
        val (saved, effect) = reduce(confirmed, Meaning.Activate)
        assertEquals(Effect.ChooseVersion("game", old.id), effect)
        assertEquals("2.0.0 · Older than 3.0.0", rowText(Row.ChooseVersion, saved).value)
        assertTrue(saved.gameFileDetail()!!.warning)
        assertEquals("2.0.0 · Older than 3.0.0 · Plays next", saved.gameFileDetail()!!.state)
        assertNull(reduce(confirmed.copy(tileActions = tile()), Meaning.Activate).second)
        val unchosen = game.copy(versions = listOf(last.copy(selected = false), old))
        val play = model.copy(tileActions = unchosen).openVersionsForPlay(GridFocus(), HostScreen.Bottom)
        val ask = reduce(reduce(play, Meaning.MoveDown).first, Meaning.Activate).first
        // From a play, the button says it plays.
        assertEquals("Play older version 2.0.0?", ask.dialog!!.title)
        assertEquals(listOf("Play 2.0.0", "Not now"), ask.dialog.buttons.map { dialogButtonLabel(it, ask.dialog.subject) })
        val (closed, launch) = reduce(reduce(ask, Meaning.MoveLeft).first, Meaning.Activate)
        assertNull(closed.panel)
        assertEquals(Effect.ChooseVersion("game", old.id, play = true), launch)
    }

    @Test fun lastOpenedAndSelectedCanBeDifferentVersions() {
        val game = tile(versions = listOf(first, second.copy(lastOpened = true)))
        val list = reduce(menu(game), Meaning.Activate).first
        assertEquals("Build 655360 · Last opened", rowText(Row.VersionFile(second.id), list).label)
        assertEquals("3.0.0", rowText(Row.VersionFile(first.id), list).label)
        assertTrue(gameFileDescription(game.versions.last()).contains("Last opened"))
        val waiting = model.copy(tileActions = game.copy(versions = game.versions.map { it.copy(selected = false) }))
            .openVersionsForPlay(GridFocus(), HostScreen.Bottom)
        assertEquals(1, waiting.panel!!.index)
        val twin = first.copy(id = 32, selected = false, lastOpened = true)
        val twins = tile(versions = listOf(first, twin))
        assertTrue(gameFileDescription(twin, versionLabel(twins, twin.id)).contains("File 32, Last opened"))
    }

    @Test fun versionNeedsTwoAndDlcOneAndBothFollowOpenWith() {
        val openWith = PlayerChoiceRow(listOf(PlayerChoice("a", label = "A"), PlayerChoice("b", label = "B")))
        val rows = actionRows(tile().copy(openWith = openWith, playTime = 5))
        assertEquals(listOf(Row.OpenWith, Row.ChooseVersion, Row.Dlc, Row.PlayTime, Row.About), rows)
        assertEquals(listOf(Row.Dlc, Row.About), actionRows(tile(versions = listOf(first))))
        assertEquals(listOf(Row.About), actionRows(tile(versions = listOf(first), dlc = emptyList())))
        // Find's menu: after Show on Home, as Open with is.
        assertEquals(listOf(Row.ShowOnHome, Row.ChooseVersion, Row.Dlc, Row.About), actionRows(tile().copy(showOnHome = "game")))
    }

    @Test fun theMenuRowsSayWhatIsChosenAndOpen() {
        val shown = menu()
        assertEquals(RowText("Version", "3.0.0"), rowText(Row.ChooseVersion, shown))
        assertEquals(RowText("DLC", "1 of 2 on · 900 MB to download"), rowText(Row.Dlc, shown))
        assertEquals(RowControl.Value("3.0.0", opens = true), rowControl(Row.ChooseVersion, shown))
        assertEquals("Open", menuVerb(Row.ChooseVersion, shown))
        val none = tile(versions = listOf(first.copy(selected = false), second))
        assertEquals("Not chosen", versionValue(none))
        assertEquals("All on · 900 MB to download", dlcValue(tile(dlc = listOf(pack, bonus.copy(selected = true)))))
        assertEquals("All off", dlcValue(tile(dlc = listOf(pack.copy(selected = false), bonus))))
        assertEquals("On · 900 MB to download", dlcValue(tile(dlc = listOf(pack))))
        assertEquals("Off", dlcValue(tile(dlc = listOf(bonus))))
    }

    @Test fun choosingAVersionKeepsItAndComesBack() {
        val shown = menu()
        val picker = reduce(shown, Meaning.Activate).first
        assertEquals(PanelLevel.GameVersions, picker.panel!!.level)
        assertEquals(0, picker.panel.index)
        assertEquals(listOf(Row.VersionFile(11), Row.VersionFile(12)), panelRows(picker.panel, picker))
        assertEquals(RowText("3.0.0", "Downloaded"), rowText(Row.VersionFile(11), picker))
        assertEquals(RowControl.Value("", healthy = true), rowControl(Row.VersionFile(11), picker))
        assertEquals("Choose", menuVerb(Row.VersionFile(12), picker))
        assertEquals("Done", menuVerb(Row.VersionFile(11), picker))
        // Back keeps what was chosen and says nothing to the library.
        val back = reduce(picker, Meaning.Back)
        assertNull(back.second)
        assertEquals(shown.panel, back.first.panel)
        // The one that plays now: A only comes back.
        assertNull(reduce(picker, Meaning.Activate).second)
        val (chosen, effect) = reduce(reduce(picker, Meaning.MoveDown).first, Meaning.Activate)
        assertEquals(Effect.ChooseVersion("game", 12), effect)
        assertEquals(PanelLevel.Actions, chosen.panel!!.level)
        assertEquals(Row.ChooseVersion, panelRows(chosen.panel, chosen)[chosen.panel.index])
        assertEquals(listOf(false, true), chosen.tileActions!!.versions.map { it.selected })
        assertEquals("Build 655360", rowText(Row.ChooseVersion, chosen).value)
        // Reopened, it lands on the new choice.
        assertEquals(1, reduce(chosen, Meaning.Activate).first.panel!!.index)
    }

    @Test fun oneShortcutTogglesTheWholeListWithoutMovingFocusOrRepeating() {
        val menu = reduce(menu(), Meaning.MoveDown).first
        val list = reduce(menu, Meaning.Activate).first
        assertEquals("Turn all off", panelHints(list)!![1].label)
        val (off, change) = reduce(list, Meaning.ActivateBottom)
        assertEquals(Effect.SetDlc("game", setOf(21L, 22L), false), change)
        assertEquals(list.panel!!.index, off.panel!!.index)
        assertTrue(off.tileActions!!.dlc.none { it.selected })
        assertNull(reduce(off, Meaning.ActivateBottom, repeatCount = 1).second)
        assertEquals("Turn all on", panelHints(off)!![1].label)
        val (on, again) = reduce(off, Meaning.ActivateBottom)
        assertEquals(Effect.SetDlc("game", setOf(21L, 22L), true), again)
        assertTrue(on.tileActions!!.dlc.all { it.selected })
        assertNull(reduce(on, Meaning.Dismiss).second)
        assertEquals("Restore 1 of 2", panelHints(off)!![2].label)
        assertEquals(list.tileActions!!.dlc, reduce(off, Meaning.Options).first.tileActions!!.dlc)
        assertNull(reduce(off, Meaning.Options, repeatCount = 1).second)
        assertEquals("Restore 1 of 2", panelHints(on)!![2].label)
        val (restored, restore) = reduce(on, Meaning.Options)
        assertEquals(Effect.SetDlc("game", setOf(22L), false), restore)
        assertEquals(list.tileActions!!.dlc, restored.tileActions!!.dlc)
        assertEquals(list.panel, restored.panel)
    }

    @Test fun restoringAMixedSetAlsoRestoresTheSkippedPackReminder() {
        val game = tile(dlc = listOf(pack.copy(selected = false, skipped = true), bonus.copy(selected = true)))
        val list = reduce(reduce(menu(game), Meaning.MoveDown).first, Meaning.Activate).first
        val off = reduce(list, Meaning.ActivateBottom).first
        assertEquals(game.dlc, reduce(off, Meaning.Options).first.tileActions!!.dlc)
        val on = reduce(off, Meaning.ActivateBottom).first
        val (restored, effect) = reduce(on, Meaning.Options)
        assertEquals(game.dlc, restored.tileActions!!.dlc)
        assertEquals(setOf(pack.id), (effect as Effect.SetDlc).restoreSkipped)
    }

    @Test fun aHeldAOpensOrChoosesOnce() {
        val shown = menu()
        assertEquals(PanelLevel.Actions, reduce(shown, Meaning.Activate, repeatCount = 1).first.panel!!.level)
        val picker = reduce(reduce(shown, Meaning.Activate).first, Meaning.MoveDown).first
        assertNull(reduce(picker, Meaning.Activate, repeatCount = 1).second)
    }

    @Test fun dlcSwitchesStayOpenAndSayTheChange() {
        val shown = menu()
        val onDlc = shown.copy(panel = shown.panel!!.copy(index = actionRows(shown.tileActions).indexOf(Row.Dlc)))
        val list = reduce(onDlc, Meaning.Activate).first
        assertEquals(PanelLevel.GameDlc, list.panel!!.level)
        assertEquals(listOf(Row.DlcFile(21), Row.DlcFile(22)), panelRows(list.panel, list))
        assertEquals(RowControl.Toggle(true), rowControl(Row.DlcFile(21), list))
        assertEquals("Turn off", menuVerb(Row.DlcFile(21), list))
        val (off, effect) = reduce(list, Meaning.Activate)
        assertEquals(Effect.SetDlc("game", setOf(21L), false), effect)
        assertEquals(list.panel, off.panel)
        assertFalse(off.tileActions!!.dlcFile(21)!!.selected)
        assertEquals("All off", rowText(Row.Dlc, off).value)
        assertNull(reduce(off, Meaning.Activate, repeatCount = 1).second)
        val (on, again) = reduce(reduce(off, Meaning.MoveDown).first, Meaning.Activate)
        assertEquals(Effect.SetDlc("game", setOf(22L), true), again)
        assertTrue(on.tileActions!!.dlcFile(22)!!.selected)
        val back = reduce(on, Meaning.Back).first
        assertEquals(PanelLevel.Actions, back.panel!!.level)
        assertEquals(Row.Dlc, panelRows(back.panel, back)[back.panel.index])
    }

    @Test fun firstPlayCanEditDlcBeforeDownloadingAndKeepTheFocusedVersion() {
        val versions = listOf(first.copy(selected = false), second).map { it.copy(extraDownloadBytes = pack.sizeBytes) }
        val play = model.copy(tileActions = tile(versions)).openVersionsForPlay(GridFocus(), HostScreen.Bottom)
        val next = reduce(play, Meaning.MoveDown).first
        assertEquals(listOf("Play", "Choose DLC", "Back"), panelHints(next)!!.map { it.label })
        val packs = reduce(next, Meaning.Options).first
        assertEquals(PanelLevel.GameDlc, packs.panel!!.level)
        assertEquals("Versions", panelHints(packs)!!.last().label)
        assertEquals(packs, reduce(packs, Meaning.Options, repeatCount = 1).first)
        assertEquals(next.panel, reduce(packs, Meaning.Options).first.panel)
        val off = reduce(packs, Meaning.Activate).first
        val back = reduce(off, Meaning.Back).first
        assertEquals(next.panel, back.panel)
        assertEquals("4.3 GB to download", rowText(Row.VersionFile(second.id), back).value)
        assertEquals(Effect.ChooseVersion("game", second.id, true), reduce(back, Meaning.Activate).second)
        assertNull(reduce(back, Meaning.Back).first.panel)
    }

    @Test fun interruptedVersionShowsTheRemainingEstimateIncludingMissingExtras() {
        val file = first.copy(downloaded = false, partialBytes = 2_100_000_000, extraDownloadBytes = pack.sizeBytes)
        val game = tile(listOf(file, second))
        assertEquals("50% downloaded · About 3.0 GB left", GameFileCopy.versionCaption(file))
        assertEquals("Version 3.0.0 · 50% downloaded · About 3.0 GB left", game.gridVersion()!!.text)
        assertEquals("50% downloaded · About 2.1 GB left",
            GameFileCopy.versionCaption(game.withDlc(setOf(pack.id), false).versions.first()))
        assertEquals("50% downloaded", GameFileCopy.versionCaption(file.copy(extraDownloadBytes = null)))
        assertEquals("4.2 GB · 50% downloaded · About 3.0 GB left", menu(game).gameFileDetail()!!.facts)
        val update = file.copy(updateCount = 1, extraDownloadBytes = 300_000_000)
        assertEquals("4.2 GB · 50% downloaded · About 2.4 GB left",
            menu(tile(listOf(update, second))).gameFileDetail()!!.facts)
        val complete = file.copy(partialBytes = file.sizeBytes)
        assertEquals("Not checked yet · 900 MB DLC to download", GameFileCopy.versionCaption(complete))
        assertEquals("Not checked yet", GameFileCopy.versionCaption(complete.copy(extraDownloadBytes = 0)))
    }

    @Test fun failedAndSkippedPacksAreVisibleOnTheGridAndInTheMenu() {
        val failed = tile(dlc = listOf(pack.copy(downloadFailed = true)))
        assertTrue(failed.gridVersion()!!.warning)
        assertTrue(dlcValue(failed).contains("Couldn’t download"))
        val skipped = tile(dlc = listOf(pack.copy(selected = false, skipped = true), bonus))
        assertEquals("Version 3.0.0 · 1 DLC pack skipped", skipped.gridVersion()!!.text)
        assertEquals("All off · 1 skipped", dlcValue(skipped))
        assertTrue(reduce(menu(skipped), Meaning.MoveDown).first.gameFileDetail()!!.factsWarning)
        assertEquals("1 DLC pack skipped", skipped.copy(versions = emptyList()).gridVersion()!!.text)
        assertNull(skipped.withDlc(setOf(pack.id), true).dlcAlert())
        assertNull(tile(dlc = listOf(pack.copy(selected = false))).dlcAlert())
    }

    @Test fun aPlayThatWaitsOnAVersionPlaysTheOneChosenAndBackPlaysNothing() {
        val waiting = model.copy(tileActions = tile(versions = listOf(first.copy(selected = false), second)))
            .openVersionsForPlay(GridFocus(cellIndex = 1), HostScreen.Bottom)
        val panel = waiting.panel!!
        assertTrue(panel.forPlay)
        assertEquals(PanelLevel.GameVersions, panel.level)
        assertEquals(HostScreen.Bottom, panel.screen)
        assertEquals("Play", menuVerb(Row.VersionFile(11), waiting))
        val (played, effect) = reduce(waiting, Meaning.Activate)
        assertEquals(Effect.ChooseVersion("game", 11, play = true), effect)
        assertNull(played.panel)
        assertEquals(GridFocus(cellIndex = 1), played.focus)
        val (closed, none) = reduce(waiting, Meaning.Back)
        assertNull(none)
        assertNull(closed.panel)
    }

    @Test fun aRescanUpdatesTheOpenListAndKeepsFocusOnTheSameFile() {
        val list = retainMenuRows(menu(), reduce(menu(), Meaning.Activate).first)
        val gone = list.copy(tileActions = list.tileActions!!.copy(versions = listOf(first, second.copy(id = 13))))
        val rows = panelRows(gone.panel!!, retainMenuRows(list, gone))
        assertTrue(Row.VersionFile(11) in rows)
        assertFalse(Row.VersionFile(12) in rows)
        assertTrue(Row.VersionFile(13) in rows)
        val moved = retainMenuRows(list, list.copy(tileActions = tile(versions = listOf(second, first))))
        assertEquals(1, moved.panel!!.index)
    }

    @Test fun aGameStillOpenSaysTheChoiceWaitsForItsNextStart() {
        val running = menu(tile().copy(restart = true))
        assertEquals(Copy.nextLaunch, panelNote(running))
        val list = reduce(running, Meaning.Activate).first
        assertEquals(Copy.nextLaunch, panelNote(list))
        assertNull(panelNote(menu()))
    }
}
